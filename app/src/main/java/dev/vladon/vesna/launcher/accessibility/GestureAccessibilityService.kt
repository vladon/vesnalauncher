package dev.vladon.vesna.launcher.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import dev.vladon.vesna.launcher.settings.GestureAction

/**
 * Performs user-selected global actions and observes no accessibility events
 * or window content. The user explicitly enables the service in the system
 * accessibility settings.
 */
class GestureAccessibilityService : AccessibilityService() {

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    companion object {
        /** The connected instance, or null while the service is unbound. */
        internal var instance: GestureAccessibilityService? = null
            private set
    }

    override fun onServiceConnected() {
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }
}

internal enum class SystemGestureResult { PERFORMED, LOCKED, SERVICE_UNAVAILABLE, UNSUPPORTED, FAILED }

internal fun performSystemGestureAction(
    action: GestureAction,
    sdkInt: Int,
    deviceLocked: Boolean?,
    performGlobalAction: ((Int) -> Boolean)?,
): SystemGestureResult {
    val globalAction = when (action) {
        GestureAction.EXPAND_QUICK_SETTINGS -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
        GestureAction.RECENT_APPS -> AccessibilityService.GLOBAL_ACTION_RECENTS
        GestureAction.SCREEN_LOCK -> if (sdkInt >= Build.VERSION_CODES.P) {
            AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
        } else {
            return SystemGestureResult.UNSUPPORTED
        }
        else -> return SystemGestureResult.UNSUPPORTED
    }
    if (deviceLocked == null) return SystemGestureResult.FAILED
    if (deviceLocked) return SystemGestureResult.LOCKED
    if (performGlobalAction == null) return SystemGestureResult.SERVICE_UNAVAILABLE
    return try {
        if (performGlobalAction(globalAction)) SystemGestureResult.PERFORMED else SystemGestureResult.FAILED
    } catch (_: SecurityException) {
        SystemGestureResult.FAILED
    }
}
