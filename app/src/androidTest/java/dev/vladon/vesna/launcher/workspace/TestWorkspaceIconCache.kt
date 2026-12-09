package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.content.ContextWrapper
import dev.vladon.vesna.launcher.data.WorkspaceIconCache
import java.io.File
import java.util.UUID

internal fun testWorkspaceIconCache(context: Context): WorkspaceIconCache {
    val directory = File(context.cacheDir, "test-workspace-icon-${UUID.randomUUID()}").apply { mkdirs() }
    val isolated = object : ContextWrapper(context) {
        override fun getFilesDir(): File = directory
        override fun getNoBackupFilesDir(): File = directory
    }
    return WorkspaceIconCache(isolated)
}
