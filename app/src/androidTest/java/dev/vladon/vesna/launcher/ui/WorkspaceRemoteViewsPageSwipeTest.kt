package dev.vladon.vesna.launcher.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceRemoteViewsPageSwipeTest : WorkspaceWidgetPageSwipeTest() {
    override val inProcessRemoteViews = true
}
