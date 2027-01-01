package dev.vladon.vesna.launcher

import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import org.junit.runner.Description
import org.junit.runner.notification.RunListener

/** Home scenarios start after setup; first-run tests use isolated preferences and databases. */
class HomeFixtureListener : RunListener() {
    override fun testRunStarted(description: Description) {
        val preferences = WorkspacePreferences(InstrumentationRegistry.getInstrumentation().targetContext)
        if (preferences.setupPending) preferences.finishSetup()
    }
}
