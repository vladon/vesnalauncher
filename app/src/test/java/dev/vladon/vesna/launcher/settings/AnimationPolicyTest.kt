package dev.vladon.vesna.launcher.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimationPolicyTest {
    @Test
    fun systemAndAppReducedMotionBothDisableLauncherMotion() {
        assertTrue(AnimationPolicy.isEnabled(reducedMotion = false, animatorsEnabled = true, accessibilityRemovesAnimations = false))
        assertFalse(AnimationPolicy.isEnabled(reducedMotion = true, animatorsEnabled = true, accessibilityRemovesAnimations = false))
        assertFalse(AnimationPolicy.isEnabled(reducedMotion = false, animatorsEnabled = false, accessibilityRemovesAnimations = false))
        assertFalse(AnimationPolicy.isEnabled(reducedMotion = false, animatorsEnabled = true, accessibilityRemovesAnimations = true))
    }

    @Test
    fun unknownLaunchPreferenceFallsBackToSystem() {
        assertEquals(AppLaunchAnimation.SYSTEM, AppLaunchAnimation.fromPreference("unknown"))
        assertEquals(AppLaunchAnimation.SYSTEM, AppLaunchAnimation.fromPreference(null))
        assertEquals(AppLaunchAnimation.NONE, AppLaunchAnimation.fromPreference("none"))
        assertEquals(AppLaunchAnimation.FADE, AppLaunchAnimation.fromPreference("fade"))
    }
}
