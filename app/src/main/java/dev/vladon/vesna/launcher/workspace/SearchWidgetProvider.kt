package dev.vladon.vesna.launcher.workspace

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.ui.HomeActivity

class SearchWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetManager.updateAppWidget(appWidgetIds, views(context))
    }

    internal companion object {
        const val ACTION_SEARCH = "dev.vladon.vesna.launcher.action.SEARCH_WIDGET"

        internal fun views(context: Context): RemoteViews {
            val search = Intent(context, HomeActivity::class.java)
                .setAction(ACTION_SEARCH)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return RemoteViews(context.packageName, R.layout.widget_search).apply {
                setOnClickPendingIntent(
                    R.id.widget_search_action,
                    PendingIntent.getActivity(context, 0, search, PendingIntent.FLAG_IMMUTABLE),
                )
            }
        }
    }
}
