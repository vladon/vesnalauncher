package dev.vladon.vesna.launcher.settings

import android.content.Context
import androidx.core.content.edit

/** Whether an overflowing open folder pages horizontally instead of scrolling vertically (#133). */
internal class FolderPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)

    /** Off by default: vertical scrolling stays the documented behavior. */
    var horizontalPaging: Boolean
        get() = prefs.getBoolean(HORIZONTAL_PAGING, false)
        set(value) = prefs.edit { putBoolean(HORIZONTAL_PAGING, value) }

    companion object {
        private const val HORIZONTAL_PAGING = "folder_horizontal_paging"
    }
}
