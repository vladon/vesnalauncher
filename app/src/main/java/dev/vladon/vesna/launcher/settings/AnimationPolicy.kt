package dev.vladon.vesna.launcher.settings

import android.animation.ValueAnimator
import android.app.ActivityOptions
import android.content.Context
import android.os.Bundle
import android.provider.Settings
import androidx.annotation.StringRes
import dev.vladon.vesna.launcher.R

internal enum class AppLaunchAnimation(val preferenceValue: String, @StringRes val label: Int) {
    SYSTEM("system", R.string.settings_app_launch_animation_system),
    FADE("fade", R.string.settings_app_launch_animation_fade),
    NONE("none", R.string.settings_app_launch_animation_none);

    companion object {
        fun fromPreference(value: String?): AppLaunchAnimation =
            entries.firstOrNull { it.preferenceValue == value } ?: SYSTEM
    }
}

/** Shared gate for Vesna-owned motion; Android's own animator and accessibility settings always win. */
internal object AnimationPolicy {
    fun isEnabled(context: Context): Boolean = isEnabled(
        context,
        reducedMotion = AppearancePreferences(context).reduceMotion,
    )

    private fun isEnabled(context: Context, reducedMotion: Boolean): Boolean = isEnabled(
        reducedMotion = reducedMotion,
        animatorsEnabled = ValueAnimator.areAnimatorsEnabled(),
        accessibilityRemovesAnimations = Settings.Secure.getInt(
            context.contentResolver,
            "accessibility_remove_animations",
            0,
        ) == 1,
    )

    internal fun isEnabled(
        reducedMotion: Boolean,
        animatorsEnabled: Boolean,
        accessibilityRemovesAnimations: Boolean,
    ): Boolean = !reducedMotion && animatorsEnabled && !accessibilityRemovesAnimations

    fun appLaunchOptions(context: Context): Bundle? {
        val preferences = AppearancePreferences(context)
        val animation = if (isEnabled(context, preferences.reduceMotion)) {
            preferences.appLaunchAnimation
        } else {
            AppLaunchAnimation.NONE
        }
        return when (animation) {
            AppLaunchAnimation.SYSTEM -> null
            AppLaunchAnimation.FADE -> ActivityOptions.makeCustomAnimation(
                context,
                android.R.anim.fade_in,
                android.R.anim.fade_out,
            ).toBundle()
            AppLaunchAnimation.NONE -> ActivityOptions.makeCustomAnimation(context, 0, 0).toBundle()
        }
    }
}
