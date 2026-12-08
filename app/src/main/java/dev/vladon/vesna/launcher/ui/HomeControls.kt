package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.util.AttributeSet
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.accessibility.AccessibilityManager
import android.widget.LinearLayout
import androidx.core.view.isVisible
import dev.vladon.vesna.launcher.R

/** Provides direct page navigation for accessibility and non-touch input. */
internal class HomeControls(context: Context, attrs: AttributeSet) : LinearLayout(context, attrs) {
    private val target = resources.getDimensionPixelSize(R.dimen.home_control_target)
    private val gap = resources.getDimensionPixelSize(R.dimen.home_control_gap)
    private val preferredGutter = resources.getDimensionPixelSize(R.dimen.home_control_gutter)
    private lateinit var pageControls: LinearLayout
    private lateinit var pagePicker: WorkspacePageIndicator
    private val accessibility = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    private var observedViewTreeObserver: ViewTreeObserver? = null
    private val accessibilityStateListener = AccessibilityManager.AccessibilityStateChangeListener {
        updateNavigationVisibility()
    }
    private val touchModeListener = ViewTreeObserver.OnTouchModeChangeListener {
        updateNavigationVisibility()
    }

    internal var pageCount: Int = 0
        set(value) {
            field = value
            updateNavigationVisibility()
        }

    internal var feedBeforeFirstPage: Boolean = false
        set(value) {
            field = value
            updateNavigationVisibility()
        }

    private fun updateNavigationVisibility() {
        if (!::pageControls.isInitialized) return
        pageControls.isVisible = (pageCount > 1 || (pageCount == 1 && feedBeforeFirstPage)) &&
            (accessibility.isEnabled || !isInTouchMode)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        accessibility.addAccessibilityStateChangeListener(accessibilityStateListener)
        observedViewTreeObserver = viewTreeObserver.also {
            it.addOnTouchModeChangeListener(touchModeListener)
        }
        updateNavigationVisibility()
    }

    override fun onDetachedFromWindow() {
        accessibility.removeAccessibilityStateChangeListener(accessibilityStateListener)
        observedViewTreeObserver?.let {
            if (it.isAlive) it.removeOnTouchModeChangeListener(touchModeListener)
        }
        observedViewTreeObserver = null
        super.onDetachedFromWindow()
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        pageControls = findViewById(R.id.workspace_page_controls)
        pagePicker = findViewById(R.id.workspace_page_indicator)
        updateNavigationVisibility()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val bounded = MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED
        val hasPicker = pageControls.isVisible
        val essentials = if (hasPicker) 3 * target + gap else 0
        // Give up outer space before shrinking any of the essential touch targets.
        val gutter = if (bounded) {
            minOf(preferredGutter, ((width - essentials) / 2).coerceAtLeast(0))
        } else preferredGutter
        if (paddingLeft != gutter) setPadding(gutter, 0, gutter, 0)
        val contentWidth = width - 2 * gutter
        val compact = hasPicker && bounded && contentWidth < essentials

        pageControls.orientation = if (compact) VERTICAL else HORIZONTAL
        pagePicker.layoutParams.width = if (bounded && hasPicker) {
            if (compact) target else {
                minOf(pagePicker.preferredWidth, contentWidth - 2 * target - gap)
                    .coerceAtLeast(target)
            }
        } else ViewGroup.LayoutParams.WRAP_CONTENT
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
