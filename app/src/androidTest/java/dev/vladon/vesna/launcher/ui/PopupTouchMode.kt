package dev.vladon.vesna.launcher.ui

import android.app.Activity
import android.graphics.Point
import android.graphics.Rect
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

internal fun <T : Activity> enterPopupTouchMode(scenario: ActivityScenario<T>, onPreviousMode: (Boolean) -> Unit) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    fun await(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }

    var previousMode = false
    val focused = await(5_000) {
        var ready = false
        scenario.onActivity {
            val decor = it.window.decorView
            ready = decor.isAttachedToWindow && decor.hasWindowFocus()
            if (ready) previousMode = decor.isInTouchMode
        }
        ready
    }
    assertTrue("Activity window did not acquire focus", focused)
    onPreviousMode(previousMode)
    instrumentation.setInTouchMode(true)
    if (await(1_000) {
        var ready = false
        scenario.onActivity { ready = it.window.decorView.hasWindowFocus() && it.window.decorView.isInTouchMode }
        ready
    }) return

    fun safeArea(activity: Activity): Rect? {
        val decor = activity.window.decorView
        val content = activity.findViewById<View>(android.R.id.content)
        val display = decor.display
        if (!decor.isAttachedToWindow || !decor.hasWindowFocus() || !content.isShown ||
            !content.isLaidOut || content.width <= 0 || content.height <= 0 || display == null
        ) return null
        val location = IntArray(2)
        content.getLocationOnScreen(location)
        val bounds = Rect(location[0], location[1], location[0] + content.width, location[1] + content.height)
        val visibleFrame = Rect().also(decor::getWindowVisibleDisplayFrame)
        val screen = Point().also(display::getRealSize)
        return bounds.takeIf { it.intersect(visibleFrame) && it.intersect(0, 0, screen.x, screen.y) }
    }

    var left = 0
    var top = 0
    var size = 0
    val areaReady = await(5_000) {
        var ready = false
        scenario.onActivity { activity ->
            size = (32 * activity.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)
            val safe = safeArea(activity)
            if (safe != null && safe.width() >= size && safe.height() >= size) {
                val decorLocation = IntArray(2)
                activity.window.decorView.getLocationOnScreen(decorLocation)
                left = safe.centerX() - decorLocation[0] - size / 2
                top = safe.centerY() - decorLocation[1] - size / 2
                ready = true
            }
        }
        ready
    }
    assertTrue("Activity content has no focused safe touch area", areaReady)

    val downSeen = AtomicBoolean(false)
    val upSeen = AtomicBoolean(false)
    lateinit var probe: View
    scenario.onActivity { activity ->
        probe = object : View(activity) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> downSeen.set(true)
                    MotionEvent.ACTION_UP -> upSeen.set(true)
                }
                return true
            }
        }.apply {
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            elevation = 10_000f
        }
        val params = FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = left
            topMargin = top
        }
        (activity.window.decorView as ViewGroup).addView(probe, params)
    }
    try {
        var x = 0f
        var y = 0f
        var details = "not measured"
        val probeReady = await(5_000) {
            var ready = false
            var ownedWindow = -1
            var packageName = ""
            scenario.onActivity { activity ->
                val decor = activity.window.decorView
                val location = IntArray(2)
                val localVisible = Rect()
                probe.getLocationOnScreen(location)
                val px = location[0] + probe.width / 2
                val py = location[1] + probe.height / 2
                val safe = safeArea(activity)
                val node = decor.createAccessibilityNodeInfo()
                ownedWindow = node.windowId
                node.recycle()
                packageName = activity.packageName
                ready = probe.isAttachedToWindow && probe.isShown && probe.isLaidOut &&
                    probe.getLocalVisibleRect(localVisible) &&
                    localVisible.contains(probe.width / 2, probe.height / 2) &&
                    safe?.contains(px, py) == true && ownedWindow >= 0
                x = px.toFloat()
                y = py.toFloat()
                details = "point=($px,$py) safe=$safe localVisible=$localVisible ownedWindow=$ownedWindow"
            }
            if (!ready) false else {
                val active = instrumentation.uiAutomation.rootInActiveWindow
                val matches = active != null && active.windowId == ownedWindow && active.packageName?.toString() == packageName
                details += " activeWindow=${active?.windowId} activePackage=${active?.packageName}"
                active?.recycle()
                matches
            }
        }
        assertTrue("Touch probe is not visible inside the active Activity window: $details", probeReady)
        val time = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        val up = MotionEvent.obtain(time, time + 1, MotionEvent.ACTION_UP, x, y, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
        var downSent = false
        try {
            instrumentation.sendPointerSync(down)
            downSent = true
        } finally {
            try {
                if (downSent) instrumentation.sendPointerSync(up)
            } finally {
                down.recycle()
                up.recycle()
            }
        }
        assertTrue("Touch did not reach the inert Activity probe: $details", await(5_000) { downSeen.get() && upSeen.get() })
        assertTrue("Window did not enter touch mode after touchscreen input", await(5_000) {
            var inTouchMode = false
            scenario.onActivity { inTouchMode = it.window.decorView.isInTouchMode }
            inTouchMode
        })
    } finally {
        scenario.onActivity { (probe.parent as? ViewGroup)?.removeView(probe) }
    }
}
