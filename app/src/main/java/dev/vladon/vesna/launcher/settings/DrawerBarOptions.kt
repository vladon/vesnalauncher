package dev.vladon.vesna.launcher.settings

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.launchHomeAssistant

internal enum class DrawerBarLogo(@StringRes val title: Int, @DrawableRes val icon: Int) {
    DEFAULT(R.string.home_search_default_icon, R.drawable.ic_home_app_search),
    SEARCH(R.string.drawer_bar_magnifier, R.drawable.ic_search),
    APPS(R.string.drawer_bar_grid, R.drawable.ic_open_drawer),
    VESNA(R.string.app_name, R.drawable.ic_drawer_vesna),
}

internal interface SearchBarAction {
    val title: Int
    val icon: Int
}

internal enum class DrawerBarAction(@StringRes override val title: Int, @DrawableRes override val icon: Int) : SearchBarAction {
    WEATHER(R.string.drawer_bar_weather, R.drawable.ic_drawer_weather),
    VOICE(R.string.drawer_bar_voice, R.drawable.ic_drawer_voice),
    ASSISTANT(R.string.settings_search_bar_assistant, R.drawable.ic_home_assistant),
    STORE(R.string.drawer_bar_store, R.drawable.ic_search_provider_store),
    GOOGLE(R.string.drawer_bar_google, R.drawable.ic_search_provider_google),
    DATE(R.string.drawer_bar_date, R.drawable.ic_drawer_calendar),
}

internal enum class HomeBarAction(
    @StringRes override val title: Int,
    @DrawableRes override val icon: Int,
    val drawerAction: DrawerBarAction?,
) : SearchBarAction {
    WEATHER(DrawerBarAction.WEATHER),
    ASSISTANT(DrawerBarAction.ASSISTANT),
    VOICE(DrawerBarAction.VOICE),
    STORE(DrawerBarAction.STORE),
    GOOGLE(DrawerBarAction.GOOGLE),
    DRAWER(R.string.settings_gesture_action_drawer, R.drawable.ic_open_drawer, null),
    DATE(DrawerBarAction.DATE);

    constructor(action: DrawerBarAction) : this(action.title, action.icon, action)
}

internal data class DrawerBarOptions(
    val logo: DrawerBarLogo = DrawerBarLogo.DEFAULT,
    val monochrome: Boolean = false,
    val actions: List<DrawerBarAction> = emptyList(),
) {
    fun encode() = buildString {
        append(logo.name).append(',').append(monochrome)
        for (action in actions) append(',').append(action.name)
    }

    companion object {
        val Default = DrawerBarOptions()

        fun decode(saved: String?): DrawerBarOptions {
            val parts = saved?.split(',') ?: return Default
            val logo = DrawerBarLogo.entries.firstOrNull { it.name == parts[0] } ?: return Default
            val mono = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: return Default
            val actions = mutableListOf<DrawerBarAction>()
            for (i in 2 until parts.size) {
                val action = DrawerBarAction.entries.firstOrNull { it.name == parts[i] } ?: continue
                if (action !in actions) actions.add(action)
            }
            return DrawerBarOptions(logo, mono, actions)
        }
    }
}

internal fun launchHomeGoogleSearch(context: Context): Boolean {
    try {
        context.startActivity(Intent(Intent.ACTION_WEB_SEARCH).setPackage("com.google.android.googlequicksearchbox"))
        return true
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, R.string.drawer_bar_unavailable, Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {
        Toast.makeText(context, R.string.drawer_bar_unavailable, Toast.LENGTH_SHORT).show()
    }
    return false
}

internal fun launchDrawerBarAction(context: Context, action: DrawerBarAction): Boolean {
    fun unavailable(): Boolean {
        Toast.makeText(context, R.string.drawer_bar_unavailable, Toast.LENGTH_SHORT).show()
        return false
    }
    try {
        val intent = when (action) {
            DrawerBarAction.ASSISTANT -> return launchHomeAssistant(context)
            DrawerBarAction.VOICE -> Intent(RecognizerIntent.ACTION_WEB_SEARCH)
            DrawerBarAction.WEATHER -> Intent(Intent.ACTION_WEB_SEARCH)
                .putExtra(SearchManager.QUERY, context.getString(R.string.drawer_bar_weather))
            DrawerBarAction.DATE -> Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
            DrawerBarAction.STORE -> context.packageManager.getLaunchIntentForPackage("com.android.vending")
            DrawerBarAction.GOOGLE -> context.packageManager.getLaunchIntentForPackage("com.google.android.googlequicksearchbox")
        } ?: return unavailable()
        context.startActivity(intent)
        return true
    } catch (_: ActivityNotFoundException) {
        unavailable()
    } catch (_: SecurityException) {
        unavailable()
    }
    return false
}
