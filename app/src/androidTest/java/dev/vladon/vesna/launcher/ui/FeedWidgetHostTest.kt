package dev.vladon.vesna.launcher.ui

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.workspace.WidgetHostManager
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedWidgetHostTest {
    @Test
    fun feedHostAllocatesAndReleasesWithoutWorkspaceRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val graph = VesnaApplication.graph(context)
        val before = graph.database.widgetDao().all()
        val host = FeedWidgetHost(context)

        assertNotEquals(WidgetHostManager.HOST_ID, FeedWidgetHost.HOST_ID)
        val id = host.allocate()
        try {
            assertTrue(id in host.appWidgetIds)
            assertEquals(before, graph.database.widgetDao().all())
        } finally {
            host.release(id)
        }

        assertFalse(id in host.appWidgetIds)
        assertEquals(before, graph.database.widgetDao().all())
    }
}
