package dev.vladon.vesna.launcher.settings

/** Home gestures a user can bind an action to (#183 phase 1). */
enum class GestureId(val preferenceKey: String) {
    SWIPE_UP("gesture_swipe_up"),
    SWIPE_DOWN("gesture_swipe_down"),
    SWIPE_LEFT("gesture_swipe_left"),
    SWIPE_RIGHT("gesture_swipe_right"),
    DOUBLE_TAP("gesture_double_tap"),
    DOUBLE_TAP_SWIPE_UP("gesture_double_tap_swipe_up"),
    DOUBLE_TAP_SWIPE_DOWN("gesture_double_tap_swipe_down"),
    TWO_FINGER_SWIPE_UP("gesture_two_finger_swipe_up"),
    TWO_FINGER_SWIPE_DOWN("gesture_two_finger_swipe_down"),
    PINCH_IN("gesture_pinch_in"),
    PINCH_OUT("gesture_pinch_out"),
    TWO_FINGER_ROTATE_COUNTERCLOCKWISE("gesture_two_finger_rotate_counterclockwise"),
    TWO_FINGER_ROTATE_CLOCKWISE("gesture_two_finger_rotate_clockwise");

    companion object {
        val ALL: List<GestureId> = entries.toList()
    }
}
