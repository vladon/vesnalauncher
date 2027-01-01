package dev.vladon.vesna.launcher.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

/** Instrumentation-only configuration activity; not a launchable app entry. */
@Suppress("DEPRECATION")
class ShortcutCatalogFixtureActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_OK, Intent()
            .putExtra(Intent.EXTRA_SHORTCUT_NAME, "Configured fixture")
            .putExtra(Intent.EXTRA_SHORTCUT_INTENT, Intent(Settings.ACTION_SETTINGS)))
        finish()
    }
}
