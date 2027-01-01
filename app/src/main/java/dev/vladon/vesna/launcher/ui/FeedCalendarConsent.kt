package dev.vladon.vesna.launcher.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import java.io.File
import java.io.IOException

internal enum class CalendarConsentScope { FEED, SEARCH }

internal class FeedCalendarConsent(
    private val context: Context,
    scope: CalendarConsentScope = CalendarConsentScope.FEED,
) {
    private val file = File(
        context.noBackupFilesDir,
        if (scope == CalendarConsentScope.FEED) "feed_calendar_connected" else "search_calendar_connected",
    )

    fun isConnected() = file.isFile

    fun disconnect() = !file.exists() || file.delete()

    fun onPermissionResult(granted: Boolean): Boolean {
        if (!granted || context.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
            return disconnect()
        }
        return try {
            file.createNewFile() || file.isFile
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
