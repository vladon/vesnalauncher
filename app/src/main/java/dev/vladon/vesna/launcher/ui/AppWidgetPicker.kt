package dev.vladon.vesna.launcher.ui

import android.app.KeyguardManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.os.UserManager
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import dev.vladon.vesna.launcher.apps.AppKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class AppWidgetPickerContent(
    val widgets: List<WidgetPickerEntry>,
    val shortcuts: List<LauncherActivityInfo>,
    val appIcon: Drawable?,
    val firstInstallTime: Long,
    val applicationUid: Int,
    val sourceDir: String,
) {
    val isEmpty: Boolean get() = widgets.isEmpty() && shortcuts.isEmpty()
}

/** Query only the selected package and profile; never allocate a widget ID here. */
internal fun loadAppWidgetPicker(context: Context, key: AppKey): AppWidgetPickerContent? {
    if (key.shortcutId != null || key.legacyId != null) return null
    if (context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true) return null
    val users = context.getSystemService(UserManager::class.java) ?: return null
    val launcher = context.getSystemService(LauncherApps::class.java) ?: return null
    return try {
        val profile = users.getUserForSerialNumber(key.userSerial) ?: return null
        if (profile !in launcher.profiles ||
            !users.isUserUnlocked(profile) ||
            users.isQuietModeEnabled(profile) ||
            users.getSerialNumberForUser(profile) != key.userSerial ||
            !launcher.isPackageEnabled(key.packageName, profile) ||
            !launcher.isActivityEnabled(android.content.ComponentName(key.packageName, key.className), profile)
        ) return null
        val pm = context.packageManager
        val app = launcher.getApplicationInfo(key.packageName, 0, profile) ?: return null
        val sourceDir = app.sourceDir
        if (app.uid < 0 || sourceDir.isNullOrBlank()) return null
        val icon = try {
            pm.getUserBadgedIcon(app.loadIcon(pm), profile)
        } catch (_: Resources.NotFoundException) {
            null
        }
        val widgets = AppWidgetManager.getInstance(context).getInstalledProvidersForPackage(key.packageName, profile).orEmpty()
            .filter { it.provider?.packageName == key.packageName && it.profile == profile }
            .mapNotNull { info ->
                try {
                    val label = info.loadLabel(pm)?.toString() ?: info.provider.shortClassName
                    WidgetPickerEntry(info, pm.getUserBadgedLabel(label, profile).toString(), widgetSpanText(info))
                } catch (_: Resources.NotFoundException) {
                    null
                }
            }
        val shortcuts = try {
            if (shortcutConfigProfileAccessible(context, profile) && launcher.hasShortcutHostPermission()) {
                val queried = launcher.getShortcutConfigActivityList(key.packageName, profile).filter {
                    it.user == profile && it.componentName.packageName == key.packageName &&
                        launcher.isActivityEnabled(it.componentName, profile)
                }
                if (shortcutConfigProfileAccessible(context, profile) && launcher.hasShortcutHostPermission()) {
                    queried
                } else emptyList()
            } else emptyList()
        } catch (_: SecurityException) {
            emptyList()
        } catch (_: IllegalStateException) {
            emptyList()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }
        val firstInstallTime = launcher.getActivityList(key.packageName, profile)
            .firstOrNull { it.componentName.className == key.className }?.firstInstallTime ?: return null
        if (firstInstallTime <= 0L) return null
        AppWidgetPickerContent(widgets, shortcuts, icon, firstInstallTime, app.uid, sourceDir)
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
        null
    }
}

internal fun widgetPreview(context: Context, entry: WidgetPickerEntry, fallback: Drawable?): Pair<Drawable?, Boolean> {
    remoteWidgetPreview(context, entry)?.let { return it to true }
    val preview = staticWidgetPreview(context, entry)
    return if (preview != null) preview to true else fallback to false
}

private fun staticWidgetPreview(context: Context, entry: WidgetPickerEntry): Drawable? {
    return try {
        entry.info.loadPreviewImage(context, context.resources.displayMetrics.densityDpi)?.let {
            context.packageManager.getUserBadgedIcon(it, entry.info.profile)
        }
    } catch (_: Resources.NotFoundException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun widgetRemoteViews(context: Context, info: AppWidgetProviderInfo): RemoteViews? {
    val generated = if (Build.VERSION.SDK_INT >= 35) {
        AppWidgetManager.getInstance(context).getWidgetPreview(
            info.provider, info.profile, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN
        )
    } else null
    return generated ?: if (Build.VERSION.SDK_INT >= 31 &&
        info.profile == Process.myUserHandle() && info.previewLayout != 0
    ) {
        RemoteViews(info.provider.packageName, info.previewLayout)
    } else null
}

internal suspend fun catalogWidgetPreview(
    context: Context,
    entry: WidgetPickerEntry,
    fallback: Lazy<Drawable?>,
): Pair<Drawable?, Boolean> {
    val remoteViews = withContext(Dispatchers.IO) {
        try {
            widgetRemoteViews(context, entry.info)
        } catch (_: Resources.NotFoundException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
    if (remoteViews != null) {
        // Detached RemoteViews inflation and drawing still require the UI thread.
        remoteWidgetPreview(context, entry) { remoteViews }?.let { return it to true }
    }
    return withContext(Dispatchers.IO) {
        val preview = staticWidgetPreview(context, entry)
        if (preview != null) preview to true else fallback.value to false
    }
}

private fun remoteWidgetPreview(
    context: Context,
    entry: WidgetPickerEntry,
    remoteViewsSource: () -> RemoteViews? = { widgetRemoteViews(context, entry.info) },
): Drawable? {
    return try {
        val info = entry.info
        val remoteViews = remoteViewsSource() ?: return null

        val parent = FrameLayout(context)
        val child = remoteViews.apply(context, parent)
        val density = context.resources.displayMetrics.density
        val width = (280 * density).toInt().coerceIn(1, 512)
        val maxHeight = (340 * density).toInt().coerceIn(1, 640)
        child.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeight, View.MeasureSpec.AT_MOST)
        )
        val height = child.measuredHeight
        if (height == 0) return null
        child.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        child.draw(Canvas(bitmap))
        context.packageManager.getUserBadgedIcon(BitmapDrawable(context.resources, bitmap), info.profile)
    } catch (_: RuntimeException) {
        null
    }
}
