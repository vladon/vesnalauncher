package dev.vladon.vesna.launcher.ui

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.UserHandle
import android.os.UserManager
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentDialog
import androidx.activity.addCallback
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_COLLAPSE
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_EXPAND
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_FORWARD
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_BACKWARD
import androidx.lifecycle.lifecycleScope
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.paletteColors
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun overviewUsesDarkSystemPalette(context: Context): Boolean {
    val preferences = AppearancePreferences(context)
    return preferences.palette == LauncherPalette.SYSTEM &&
        (preferences.themeMode == ThemeMode.LIGHT ||
            (preferences.themeMode == ThemeMode.SYSTEM &&
                (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_NO))
}

/** A focusable, transparent edit layer over the live workspace. */
internal class HomeEditOverview(
    context: Context,
    currentPage: CharSequence,
    isMainPage: Boolean,
    private val onChoosePage: (() -> Unit)?,
    onWallpaper: (() -> Unit)?,
    onSettings: () -> Unit,
    widgetCatalog: ComposeView?,
    catalogExpanded: MutableState<Boolean>,
    onMore: ((View) -> Unit)?,
    private var catalogProfileSerials: Set<Long> = emptySet(),
    private val onPageSwipe: ((Boolean) -> Unit)? = null,
    private val onAddPage: (() -> Unit)? = null,
) : ComponentDialog(context) {
    private val hasWidgetCatalog = widgetCatalog != null
    private lateinit var pageButton: ImageButton
    private lateinit var preview: PagePreview
    private lateinit var addPage: TextView
    private lateinit var sheet: LinearLayout
    private var moreButton: View? = null
    private var previewLabel: CharSequence = currentPage
    private var previousPageAvailable = false
    private var nextPageAvailable = false
    private var receiverRegistered = false
    private val securityReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF,
                Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE,
                Intent.ACTION_MANAGED_PROFILE_REMOVED,
                Intent.ACTION_MANAGED_PROFILE_AVAILABLE,
                Intent.ACTION_MANAGED_PROFILE_ADDED,
                Intent.ACTION_MANAGED_PROFILE_UNLOCKED,
                Intent.ACTION_USER_UNLOCKED,
                "android.intent.action.PROFILE_ACCESSIBLE",
                "android.intent.action.PROFILE_INACCESSIBLE" -> dismiss()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (!hasWidgetCatalog) return

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
            addAction(Intent.ACTION_USER_UNLOCKED)
            addAction("android.intent.action.PROFILE_ACCESSIBLE")
            addAction("android.intent.action.PROFILE_INACCESSIBLE")
        }
        try {
            ContextCompat.registerReceiver(context, securityReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        } catch (_: SecurityException) {
            rejectCatalogOnStart()
            return
        } catch (_: IllegalStateException) {
            rejectCatalogOnStart()
            return
        }
        if (!catalogProfilesAccessible(catalogProfileSerials)) rejectCatalogOnStart()
    }

    private fun rejectCatalogOnStart() {
        window?.decorView?.apply {
            visibility = View.INVISIBLE
            post { dismiss() }
        }
    }

    internal fun acceptCatalogProfiles(profiles: Set<UserHandle>, serials: Set<Long>): Boolean {
        if (!isShowing) return false
        if (!catalogProfilesAccessible(serials, profiles)) {
            dismiss()
            return false
        }
        catalogProfileSerials = serials
        return true
    }

    private fun catalogProfilesAccessible(serials: Set<Long>, expectedProfiles: Set<UserHandle>? = null): Boolean {
        return try {
            val userManager = context.getSystemService(Context.USER_SERVICE) as? UserManager ?: return false
            val profiles = accessibleWidgetProfiles(context)
            if (expectedProfiles != null && profiles.toSet() != expectedProfiles) return false
            val accessibleSerials = profiles
                .map { userManager.getSerialNumberForUser(it) }
                .toSet()
            val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return false
            accessibleSerials.containsAll(serials) && !keyguard.isDeviceLocked
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    override fun onStop() {
        if (receiverRegistered) {
            context.unregisterReceiver(securityReceiver)
            receiverRegistered = false
        }
        super.onStop()
    }

    private val dynamicPalette = !AppearancePreferences(context).palette.isLegacy
    private val overviewDarkColors = if (hasWidgetCatalog && overviewUsesDarkSystemPalette(context)) context.paletteColors(LauncherPalette.SYSTEM).dark else null
    private val sheetInk = overviewDarkColors?.onSurface?.toArgb() ?: if (dynamicPalette) context.vesnaPaletteColor(R.attr.home_control_on_surface) else Color.WHITE
    private val sheetSurface = overviewDarkColors?.surface?.toArgb() ?: if (dynamicPalette) context.vesnaPaletteColor(R.attr.home_control_surface) else 0xFF121212.toInt()

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        var safeTop = 0
        var safeBottom = 0
        lateinit var controls: LinearLayout
        lateinit var arrangeControls: (Boolean, Int) -> Unit
        val root = object : FrameLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                arrangeControls(catalogExpanded.value, View.MeasureSpec.getSize(heightMeasureSpec))
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }

            override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
                super.onLayout(changed, left, top, right, bottom)
                if (preview.visibility == View.VISIBLE) {
                    val previewTop = safeTop + dp(48)
                    val previewHeight = (controls.top - previewTop).coerceAtLeast(0)
                    val params = preview.layoutParams as FrameLayout.LayoutParams
                    params.topMargin = previewTop
                    params.height = previewHeight
                    val size = minOf(dp(80), maxOf(dp(48), previewHeight))
                    val plusParams = addPage.layoutParams
                    val plusChanged = plusParams.width != size || plusParams.height != size
                    if (plusChanged) {
                        plusParams.width = size
                        plusParams.height = size
                        addPage.layoutParams = plusParams
                    }
                    if (preview.left != 0 || preview.top != previewTop || preview.right != width ||
                        preview.bottom != previewTop + previewHeight || plusChanged) {
                        preview.measure(
                            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(previewHeight, View.MeasureSpec.EXACTLY),
                        )
                        preview.layout(0, previewTop, width, previewTop + previewHeight)
                    }
                }
            }
        }.apply {
            setOnClickListener { dismiss() }
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        preview = PagePreview(context)
        val previewParams = FrameLayout.LayoutParams(MATCH_PARENT, 0, Gravity.TOP)
        root.addView(preview, previewParams)
        addPage = TextView(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFEEEEEE.toInt())
            }
            text = "+"
            textSize = 52f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER
            contentDescription = context.getString(R.string.menu_add_workspace_page)
            visibility = View.GONE
            isFocusable = true
            setOnClickListener { onAddPage?.invoke() }
        }
        preview.addView(addPage, FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER))
        val page = ImageButton(context).apply {
            background = InsetDrawable(rounded(if (isMainPage) Color.WHITE else 0xAA323238.toInt(), 15), dp(9))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(16), dp(16), dp(16), dp(16))
            setImageDrawable(icon(R.drawable.ic_home_edit_main, 22, if (isMainPage) 0xFF535358.toInt() else Color.WHITE))
            contentDescription = currentPage
            if (onChoosePage != null) {
                setOnClickListener { if (it.isClickable) { dismiss(); onChoosePage() } }
                isFocusable = true
                ViewCompat.replaceAccessibilityAction(this, ACTION_CLICK, context.getString(R.string.workspace_choose_page)) { host, _ ->
                    host.isClickable && host.performClick()
                }
            } else {
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            }
        }
        pageButton = page
        root.addView(page, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.CENTER_HORIZONTAL))

        controls = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val actions = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, if (widgetCatalog != null) dp(32) else dp(24))
        }
        if (onWallpaper != null) {
            actions.addView(action(R.string.home_edit_wallpapers, R.drawable.ic_home_edit_wallpaper, true, onWallpaper),
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        val settings = action(R.string.settings_tab_settings, R.drawable.ic_home_edit_settings, true, onSettings)
        actions.addView(settings, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val actionsParams = LinearLayout.LayoutParams(dp(252), WRAP_CONTENT).apply { gravity = Gravity.CENTER_HORIZONTAL }
        controls.addView(actions, actionsParams)

        sheet = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val corner = dp(28).toFloat()
            background = GradientDrawable().apply {
                setColor(sheetSurface)
                cornerRadii = floatArrayOf(corner, corner, corner, corner, 0f, 0f, 0f, 0f)
            }
        }
        fun setCatalogExpanded(expand: Boolean) {
            if (widgetCatalog == null || catalogExpanded.value == expand) return
            if (!expand) {
                currentFocus?.clearFocus()
                window?.let { WindowCompat.getInsetsController(it, widgetCatalog).hide(WindowInsetsCompat.Type.ime()) }
            }
            catalogExpanded.value = expand
        }

        val grip = View(context).apply {
            background = rounded(overviewDarkColors?.outline?.toArgb() ?: if (dynamicPalette) context.vesnaPaletteColor(R.attr.vesna_outline) else 0xFF929292.toInt(), 2)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val handle = FrameLayout(context).apply {
            addView(grip, FrameLayout.LayoutParams(dp(24), dp(4), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(8)
            })
            if (widgetCatalog == null) {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            } else {
                contentDescription = context.getString(R.string.home_edit_widgets)
                isFocusable = true
                background = ripple()
                setOnClickListener { setCatalogExpanded(!catalogExpanded.value) }
                setHandleSwipe(::setCatalogExpanded)
                ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                    override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                        super.onInitializeAccessibilityNodeInfo(host, info)
                        info.className = android.widget.Button::class.java.name
                        info.addAction(if (catalogExpanded.value) ACTION_COLLAPSE else ACTION_EXPAND)
                    }

                    override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                        when (action) {
                            ACTION_EXPAND.id -> setCatalogExpanded(true)
                            ACTION_COLLAPSE.id -> setCatalogExpanded(false)
                            else -> return super.performAccessibilityAction(host, action, args)
                        }
                        return true
                    }
                })
            }
        }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        if (widgetCatalog != null) {
            row.addView(action(R.string.home_edit_widgets, R.drawable.ic_home_edit_widgets, false) {
                setCatalogExpanded(!catalogExpanded.value)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        if (onMore != null) {
            val more = ImageButton(context).apply {
                background = ripple()
                setImageDrawable(icon(R.drawable.ic_popup_more, 24, sheetInk))
                contentDescription = context.getString(R.string.home_edit_more_options)
                setOnClickListener { onMore(it) }
                isFocusable = true
            }
            moreButton = more
            row.addView(more, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        val header = FrameLayout(context).apply {
            addView(row, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP).apply {
                topMargin = dp(20)
            })
            addView(handle, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        }
        sheet.addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val catalogParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) }
        if (widgetCatalog != null) sheet.addView(widgetCatalog, catalogParams)
        val showSheet = widgetCatalog != null || onMore != null
        val sheetParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        if (showSheet) controls.addView(sheet, sheetParams)
        val controlsParams = FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM)
        root.addView(controls, controlsParams)
        ViewCompat.setAccessibilityPaneTitle(root, context.getString(R.string.home_options))
        var previewBottom = 0
        var imeBottom = 0
        var imeOverNav = false
        arrangeControls = { expanded, availableHeight ->
            val compact = !expanded && showSheet && sheet.visibility == View.VISIBLE && availableHeight > 0 && availableHeight < dp(440)
            val orientation = if (compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            val actionsWidth = if (compact) 0 else dp(252)
            val actionsWeight = if (compact) 0.4f else 0f
            val actionsGravity = if (compact) Gravity.BOTTOM else Gravity.CENTER_HORIZONTAL
            val sheetWidth = if (compact) 0 else MATCH_PARENT
            val sheetWeight = if (compact) 0.6f else 0f
            val sheetGravity = if (compact) Gravity.BOTTOM else -1
            val bottomPadding = if (compact) safeBottom + dp(8) else if (widgetCatalog != null) dp(32) else dp(24)
            var changed = false
            if (controls.orientation != orientation) { controls.orientation = orientation; changed = true }
            val controlsGravity = Gravity.START or (if (compact) Gravity.BOTTOM else Gravity.TOP)
            if (controls.gravity != controlsGravity) { controls.gravity = controlsGravity; changed = true }
            if (actionsParams.width != actionsWidth || actionsParams.weight != actionsWeight || actionsParams.gravity != actionsGravity) {
                actionsParams.width = actionsWidth
                actionsParams.weight = actionsWeight
                actionsParams.gravity = actionsGravity
                changed = true
            }
            if (sheetParams.width != sheetWidth || sheetParams.weight != sheetWeight || sheetParams.gravity != sheetGravity) {
                sheetParams.width = sheetWidth
                sheetParams.weight = sheetWeight
                sheetParams.gravity = sheetGravity
                changed = true
            }
            if (actions.paddingBottom != bottomPadding) {
                actions.setPadding(actions.paddingLeft, actions.paddingTop, actions.paddingRight, bottomPadding)
                changed = true
            }
            if (changed) controls.requestLayout()
        }
        fun updateSheetLayout(expanded: Boolean) {
            arrangeControls(expanded, root.height)
            page.visibility = if (expanded) View.GONE else View.VISIBLE
            preview.visibility = if (expanded) View.GONE else View.VISIBLE
            row.visibility = if (expanded) View.GONE else View.VISIBLE
            actions.visibility = if (expanded || imeOverNav) View.GONE else View.VISIBLE
            val catalogTopMargin = if (expanded) 0 else dp(4)
            if (widgetCatalog != null && catalogParams.topMargin != catalogTopMargin) {
                catalogParams.topMargin = catalogTopMargin
                widgetCatalog.requestLayout()
            }
            sheet.setPadding(dp(16), 0, dp(16),
                maxOf(imeBottom, if (widgetCatalog != null && !expanded) previewBottom else safeBottom) +
                    if (widgetCatalog == null) dp(32) else if (expanded) dp(4) else 0)
            val height = if (expanded) MATCH_PARENT else WRAP_CONTENT
            val topMargin = if (expanded) safeTop + dp(8) else 0
            if (controlsParams.height != height || controlsParams.topMargin != topMargin) {
                controlsParams.height = height
                controlsParams.topMargin = topMargin
                controls.requestLayout()
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            if (safeTop != safe.top) {
                safeTop = safe.top
                root.requestLayout()
            }
            safeBottom = safe.bottom
            previewBottom = insets.getInsets(WindowInsetsCompat.Type.tappableElement() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.systemOverlays()).bottom
            imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            imeOverNav = imeBottom > safeBottom
            page.layoutParams = (page.layoutParams as FrameLayout.LayoutParams).apply { topMargin = safe.top }
            updateSheetLayout(catalogExpanded.value)
            controls.setPadding(safe.left, 0, safe.right, if (sheet.visibility == View.VISIBLE && showSheet) 0 else safe.bottom)
            insets
        }
        if (widgetCatalog != null) {
            val collapseOnBack = onBackPressedDispatcher.addCallback(enabled = false) { setCatalogExpanded(false) }
            lifecycleScope.launch {
                snapshotFlow { catalogExpanded.value }.collect { expanded ->
                    collapseOnBack.isEnabled = expanded
                    updateSheetLayout(expanded)
                }
            }
        }
        setContentView(root)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR)
            WindowCompat.setDecorFitsSystemWindows(this, false)
            if (Build.VERSION.SDK_INT >= 28) {
                val params = attributes
                params.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                if (Build.VERSION.SDK_INT >= 30) {
                    params.fitInsetsTypes = 0
                    params.fitInsetsSides = 0
                }
                attributes = params
            }
            if (showSheet) {
                WindowCompat.getInsetsController(this, root).isAppearanceLightNavigationBars =
                    ColorUtils.calculateLuminance(sheetSurface) > .5
            }
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
            if (android.os.Build.VERSION.SDK_INT >= 29) isNavigationBarContrastEnforced = false
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            setLayout(MATCH_PARENT, MATCH_PARENT)
        }
        settings.requestFocus()
    }

    internal fun showPage(
        currentPage: CharSequence, isMainPage: Boolean, isAddPreview: Boolean,
        canChoosePage: Boolean, canGoPrevious: Boolean, canGoNext: Boolean,
        moreAvailable: Boolean, creating: Boolean,
    ) {
        previewLabel = currentPage
        previousPageAvailable = canGoPrevious
        nextPageAvailable = canGoNext
        pageButton.contentDescription = currentPage
        pageButton.setImageDrawable(icon(R.drawable.ic_home_edit_main, 22, if (isMainPage && !isAddPreview) 0xFF535358.toInt() else Color.WHITE))
        val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (isMainPage && !isAddPreview) Color.WHITE else Color.TRANSPARENT)
            if (!isMainPage || isAddPreview) setStroke(dp(2), Color.WHITE)
        }
        pageButton.background = InsetDrawable(circle, dp(9))
        val chooseEnabled = onChoosePage != null && canChoosePage && !isAddPreview
        pageButton.isClickable = chooseEnabled
        pageButton.isFocusable = chooseEnabled
        if (chooseEnabled) {
            ViewCompat.replaceAccessibilityAction(pageButton, ACTION_CLICK, context.getString(R.string.workspace_choose_page)) { host, _ ->
                host.isClickable && host.performClick()
            }
        } else {
            ViewCompat.removeAccessibilityAction(pageButton, ACTION_CLICK.id)
        }
        addPage.visibility = if (isAddPreview) View.VISIBLE else View.GONE
        addPage.isEnabled = !creating
        moreButton?.visibility = if (moreAvailable) View.VISIBLE else View.GONE
        if (!hasWidgetCatalog) {
            sheet.visibility = if (moreAvailable) View.VISIBLE else View.GONE
            ViewCompat.requestApplyInsets(sheet)
        }
        preview.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        pageButton.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }

    private inner class PagePreview(context: Context) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var startX = 0f
        private var startY = 0f
        private var moved = false
        private var cancelled = false

        init {
            isFocusable = onPageSwipe != null
            importantForAccessibility = if (onPageSwipe != null) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            setOnClickListener { dismiss() }
            ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.contentDescription = previewLabel
                    if (onPageSwipe != null && previousPageAvailable) info.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(ACTION_SCROLL_BACKWARD.id, context.getString(R.string.workspace_previous_page)))
                    if (onPageSwipe != null && nextPageAvailable) info.addAction(
                        AccessibilityNodeInfoCompat.AccessibilityActionCompat(ACTION_SCROLL_FORWARD.id, context.getString(R.string.workspace_next_page)))
                }

                override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
                    val forward = when (action) {
                        ACTION_SCROLL_BACKWARD.id -> false
                        ACTION_SCROLL_FORWARD.id -> true
                        else -> return super.performAccessibilityAction(host, action, args)
                    }
                    return navigate(forward)
                }
            })
        }

        private fun navigate(forward: Boolean): Boolean {
            val callback = onPageSwipe ?: return false
            if (if (forward) !nextPageAvailable else !previousPageAvailable) return false
            callback(forward)
            return true
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    moved = false
                    cancelled = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    cancelled = true
                    return true
                }
                MotionEvent.ACTION_MOVE -> if (abs(event.x - startX) > slop || abs(event.y - startY) > slop) {
                    moved = true
                    return true
                }
            }
            return false
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    moved = false
                    cancelled = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> cancelled = true
                MotionEvent.ACTION_MOVE -> if (abs(event.x - startX) > slop || abs(event.y - startY) > slop) moved = true
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - startX
                    val dy = event.y - startY
                    if (!cancelled) {
                        if (abs(dx) >= maxOf(dp(48), width / 8) && abs(dx) > abs(dy)) {
                            navigate((dx < 0f) != (layoutDirection == View.LAYOUT_DIRECTION_RTL))
                        } else if (!moved && abs(dx) <= slop && abs(dy) <= slop) {
                            performClick()
                        }
                    }
                }
                MotionEvent.ACTION_CANCEL -> cancelled = true
            }
            return true
        }

        override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                val forward = (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) != (layoutDirection == View.LAYOUT_DIRECTION_RTL)
                return navigate(forward) || super.onKeyUp(keyCode, event)
            }
            return super.onKeyUp(keyCode, event)
        }
    }

    private fun View.setHandleSwipe(onSwipe: (expand: Boolean) -> Unit) {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        val swipeDistance = maxOf(slop, dp(24))
        var startX = 0f
        var startY = 0f
        var moved = false
        var cancelled = false
        setOnTouchListener { view, event ->
            val dx = event.rawX - startX
            val dy = event.rawY - startY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    moved = false
                    cancelled = false
                    view.isPressed = true
                }
                MotionEvent.ACTION_MOVE -> if (abs(dx) > slop || abs(dy) > slop) {
                    moved = true
                    view.isPressed = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    cancelled = true
                    view.isPressed = false
                }
                MotionEvent.ACTION_UP -> {
                    view.isPressed = false
                    if (!cancelled) {
                        if (abs(dy) >= swipeDistance && abs(dy) > abs(dx)) onSwipe(dy < 0f)
                        else if (!moved && abs(dx) <= slop && abs(dy) <= slop) view.performClick()
                    }
                }
                MotionEvent.ACTION_CANCEL -> view.isPressed = false
            }
            true
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_ESCAPE) return super.onKeyUp(keyCode, event)
        dismiss()
        return true
    }

    private fun action(label: Int, drawable: Int, aboveSheet: Boolean, click: () -> Unit) = TextView(context).apply {
        setText(label)
        textSize = if (aboveSheet) 14f else 16f
        setTextColor(if (aboveSheet) Color.WHITE else sheetInk)
        gravity = if (aboveSheet) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
        minHeight = dp(48)
        setPadding(dp(12), dp(8), dp(12), dp(8))
        val graphic = icon(drawable, if (aboveSheet) 48 else 24, if (!aboveSheet && dynamicPalette) sheetInk else null)
        if (aboveSheet) {
            setCompoundDrawablesRelative(null, graphic, null, null)
            setShadowLayer(dp(2).toFloat(), 0f, 1f, Color.BLACK)
        } else {
            setCompoundDrawablesRelative(graphic, null, null, null)
        }
        compoundDrawablePadding = dp(8)
        background = ripple()
        setOnClickListener { if (aboveSheet) dismiss(); click() }
        isFocusable = true
    }

    private fun icon(resource: Int, size: Int, tint: Int? = null) = context.getDrawable(resource)?.mutate()?.apply {
        if (tint != null) setTint(tint)
        setBounds(0, 0, dp(size), dp(size))
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun ripple(): android.graphics.drawable.Drawable? {
        val value = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true)
        return if (value.resourceId == 0) null else context.getDrawable(value.resourceId)
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
}
