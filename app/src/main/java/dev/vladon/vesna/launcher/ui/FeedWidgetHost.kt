package dev.vladon.vesna.launcher.ui

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.os.UserManager
import dev.vladon.vesna.launcher.workspace.WidgetHostManager

internal data class FeedCardWidget(
    val appWidgetId: Int,
    val providerPackage: String,
    val providerClass: String,
    val userSerial: Long,
)

/** A separate platform host: Feed widget IDs never enter the workspace database. */
internal class FeedWidgetHost(context: Context) : AppWidgetHost(context.applicationContext, HOST_ID) {
    companion object {
        const val HOST_ID = 1109
    }

    private val appContext = context.applicationContext
    private val manager = AppWidgetManager.getInstance(appContext)
    private val users = appContext.getSystemService(UserManager::class.java)

    fun allocate(): Int = allocateAppWidgetId()

    fun startConfiguration(activity: Activity, appWidgetId: Int, requestCode: Int): Boolean {
        val info = providerInfo(appWidgetId) ?: return false
        if (info.configure == null) return false
        startAppWidgetConfigureActivityForResult(activity, appWidgetId, 0, requestCode, null)
        return true
    }

    fun providerInfo(appWidgetId: Int): AppWidgetProviderInfo? {
        if (appWidgetId !in appWidgetIds) return null
        return try {
            manager.getAppWidgetInfo(appWidgetId)?.takeIf { it.profile in accessibleWidgetProfiles(appContext) }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun providerInfo(widget: FeedCardWidget): AppWidgetProviderInfo? {
        val info = providerInfo(widget.appWidgetId) ?: return null
        return try {
            info.takeIf {
                it.provider == ComponentName(widget.providerPackage, widget.providerClass) &&
                    users.getSerialNumberForUser(info.profile) == widget.userSerial
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun label(widget: FeedCardWidget): CharSequence? = try {
        providerInfo(widget)?.loadLabel(appContext.packageManager)
    } catch (_: android.content.res.Resources.NotFoundException) {
        null
    }

    fun createView(widget: FeedCardWidget): AppWidgetHostView? {
        val info = providerInfo(widget) ?: return null
        return createView(appContext, widget.appWidgetId, info).also { view ->
            view.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                val width = right - left
                val height = bottom - top
                if (width > 0 && height > 0 && (width != oldRight - oldLeft || height != oldBottom - oldTop)) {
                    WidgetHostManager.updateSize(view, width, height)
                }
            }
        }
    }

    fun release(widget: FeedCardWidget) {
        if (widget.appWidgetId !in appWidgetIds) return
        val info = manager.getAppWidgetInfo(widget.appWidgetId)
        if (info != null && (info.provider != ComponentName(widget.providerPackage, widget.providerClass) ||
                users.getSerialNumberForUser(info.profile) != widget.userSerial)
        ) return
        release(widget.appWidgetId)
    }

    fun release(appWidgetId: Int) {
        if (appWidgetId in appWidgetIds) deleteAppWidgetId(appWidgetId)
    }

    fun reconcile(retainedIds: Set<Int>) {
        appWidgetIds.filterNot { it in retainedIds }.forEach(::release)
    }

}
