package dev.vladon.vesna.launcher.ui

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Process
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.GridCanvas
import dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageSnapshotPrivacyTest {
    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun detachedSensitiveDescendantIsNotOverriddenByItsParent() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = FrameLayout(context).apply { contentSensitivity = View.CONTENT_SENSITIVITY_NOT_SENSITIVE }
        val nested = FrameLayout(context).apply { contentSensitivity = View.CONTENT_SENSITIVITY_NOT_SENSITIVE }
        val marker = TextView(context).apply {
            text = "PUBLIC_TEST_MARKER"
            visibility = View.INVISIBLE
            contentSensitivity = View.CONTENT_SENSITIVITY_SENSITIVE
        }
        nested.addView(marker)
        root.addView(nested)
        assertFalse(root.isShown)
        assertTrue(pageTreeHasSensitiveContent(root))
        marker.contentSensitivity = View.CONTENT_SENSITIVITY_NOT_SENSITIVE
        assertFalse(pageTreeHasSensitiveContent(root))
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun automaticAutofillSensitivityIsPreservedForDetachedChildren() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = FrameLayout(context)
        val child = TextView(context).apply {
            text = "PUBLIC_AUTOFILL_MARKER"
            setAutofillHints(View.AUTOFILL_HINT_PASSWORD)
        }
        root.addView(child)
        assumeTrue("Platform auto-sensitivity heuristic is disabled", child.isContentSensitive)
        assertTrue(pageTreeHasSensitiveContent(root))
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun emptyOrAsynchronouslyBoundWidgetIsAlwaysSensitive() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = FrameLayout(context)
        val widget = WidgetCellView(context).apply {
            contentSensitivity = View.CONTENT_SENSITIVITY_NOT_SENSITIVE
        }
        root.addView(widget)
        assertTrue(pageTreeHasSensitiveContent(root))
        val later = TextView(context).apply { text = "PUBLIC_ASYNC_MARKER" }
        widget.installHost(later)
        assertTrue(pageTreeHasSensitiveContent(root))
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun capturedPixelsAreMarkedWhenAChildBecomesSensitiveDuringDraw() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = FrameLayout(context)
        val child = object : View(context) {
            init {
                setWillNotDraw(false)
                contentSensitivity = View.CONTENT_SENSITIVITY_NOT_SENSITIVE
            }

            override fun onDraw(canvas: Canvas) {
                canvas.drawColor(Color.RED)
                contentSensitivity = View.CONTENT_SENSITIVITY_SENSITIVE
            }
        }
        root.addView(child, FrameLayout.LayoutParams(32, 32))
        root.measure(View.MeasureSpec.makeMeasureSpec(32, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(32, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 32, 32)
        val snapshot = capturePagePrivacySnapshot(root, containsWidget = false)
        try {
            assertTrue(snapshot.sensitive)
            assertEquals(Color.RED, snapshot.bitmap.getPixel(16, 16))
        } finally {
            snapshot.bitmap.recycle()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun paddedWidgetSnapshotRemainsSensitive() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val workspace = WorkspaceView(context).apply {
            setWorkspacePadding(24, 8)
            widgetCanAttach = { true }
            widgetViewProvider = { View(context).apply { setBackgroundColor(Color.MAGENTA) } }
        }
        val widget = WidgetEntity(id = 1, appWidgetId = 7, providerPackage = "test", providerClass = "Widget",
            pageId = 1, cellIndex = 0, spanX = 1, spanY = 1)
        workspace.bind(GridCanvas(4, 4), mapOf(0 to CellContent.WidgetCell(widget)))
        workspace.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        workspace.layout(0, 0, 400, 600)
        val child = requireNotNull(workspace.findChildForCell(0))
        val snapshot = capturePagePrivacySnapshot(workspace, containsWidget = true)
        try {
            assertTrue(snapshot.sensitive)
            assertTrue(child.left > 0 && child.top > 0)
            assertEquals(Color.MAGENTA, snapshot.bitmap.getPixel((child.left + child.right) / 2, (child.top + child.bottom) / 2))
        } finally {
            snapshot.bitmap.recycle()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun aWidgetPlacementIsProtectedEvenBeforeItsHostViewExists() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = View(context).apply { setBackgroundColor(Color.BLUE) }
        root.measure(View.MeasureSpec.makeMeasureSpec(8, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(8, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 8, 8)
        val snapshot = capturePagePrivacySnapshot(root, containsWidget = true)
        try {
            assertTrue(snapshot.sensitive)
            assertEquals(Color.BLUE, snapshot.bitmap.getPixel(4, 4))
        } finally {
            snapshot.bitmap.recycle()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun realRemoteViewsHostSnapshotStaysProtectedUntilBothRetirementCallbacks() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val provider = ComponentName(context, WidgetFixtureProvider::class.java)
        val info = requireNotNull(
            AppWidgetManager.getInstance(context)
                .getInstalledProvidersForPackage(context.packageName, Process.myUserHandle())
                .firstOrNull { it.provider == provider }
        ) { "The app's debug widget fixture provider must be installed" }
        val remoteViews = RemoteViews("android", android.R.layout.simple_list_item_1).apply {
            setTextViewText(android.R.id.text1, "")
            setInt(android.R.id.text1, "setBackgroundColor", Color.MAGENTA)
        }
        val widget = AppWidgetHostView(context).apply {
            setAppWidget(12345, info)
            updateAppWidget(remoteViews)
            measure(View.MeasureSpec.makeMeasureSpec(96, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(96, View.MeasureSpec.EXACTLY))
            layout(0, 0, 96, 96)
        }
        val captured = capturePagePrivacySnapshot(widget, containsWidget = false)
        val replacement = bitmap(Color.BLUE)
        try {
            assertTrue("An actual widget host must mark its captured pixels sensitive", captured.sensitive)
            assertEquals(Color.MAGENTA, captured.bitmap.getPixel(48, 48))
            for (frameFirst in listOf(true, false)) {
                val container = FrameLayout(context)
                lateinit var fence: PagePrivacyFrameFence
                val guard = PageSnapshotPrivacyGuard(container) { _, release ->
                    fence = PagePrivacyFrameFence(release)
                    true
                }
                val marker = requireNotNull(guard.marker)
                val incoming = ImageView(context)
                guard.initialize(incoming)
                guard.show(incoming, captured)
                assertTrue(incoming.isContentSensitive)
                guard.show(incoming, PagePrivacySnapshot(replacement, false))
                assertEquals(Color.BLUE, ((incoming.drawable as BitmapDrawable).bitmap).getPixel(0, 0))
                assertFalse(incoming.isContentSensitive)
                assertTrue("The prior widget frame must remain protected", marker.isContentSensitive)
                guard.retire()
                if (frameFirst) fence.onFrameCommitted() else fence.onTransactionCommitted()
                assertTrue(marker.isContentSensitive)
                assertTrue(container.indexOfChild(marker) >= 0)
                if (frameFirst) fence.onTransactionCommitted() else fence.onFrameCommitted()
                assertEquals(-1, container.indexOfChild(marker))
            }
        } finally {
            captured.bitmap.recycle()
            replacement.recycle()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun sensitiveSnapshotsKeepTheWindowProtectedAcrossReplacementUntilTheFence() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val host = FrameLayout(context)
        val completions = mutableListOf<() -> Unit>()
        val guard = PageSnapshotPrivacyGuard(host) { _, complete -> completions += complete; true }
        val marker = requireNotNull(guard.marker)
        val outgoing = ImageView(context)
        val incoming = ImageView(context)
        guard.initialize(outgoing)
        guard.initialize(incoming)
        assertFalse(marker.isContentSensitive)
        assertTrue(outgoing.isContentSensitive)
        assertTrue(incoming.isContentSensitive)
        val red = bitmap(Color.RED)
        val blue = bitmap(Color.BLUE)
        try {
            val cachedSensitive = PagePrivacySnapshot(red, true)
            guard.show(outgoing, cachedSensitive)
            guard.show(incoming, PagePrivacySnapshot(blue, false))
            assertTrue(outgoing.isContentSensitive)
            assertFalse(incoming.isContentSensitive)
            assertTrue(marker.isContentSensitive)
            guard.show(outgoing, PagePrivacySnapshot(blue, false))
            assertTrue("A replaced sensitive bitmap can still be on screen", marker.isContentSensitive)
            guard.show(incoming, cachedSensitive)
            assertTrue(incoming.isContentSensitive)
            guard.retire()
            guard.retire()
            assertEquals(1, completions.size)
            assertTrue("The guard must survive until the replacement frame fence", host.indexOfChild(marker) >= 0)
            assertTrue(marker.isContentSensitive)
            completions.single().invoke()
            assertEquals(-1, host.indexOfChild(marker))
        } finally {
            red.recycle()
            blue.recycle()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun sensitivityAddedAfterCaptureIsLatchedBeforeTheSourceRebinds() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val host = FrameLayout(context)
        val callbacks = mutableListOf<() -> Unit>()
        val guard = PageSnapshotPrivacyGuard(host) { _, complete -> callbacks += complete; true }
        val marker = requireNotNull(guard.marker)
        val source = FrameLayout(context)
        val child = TextView(context).apply { text = "PUBLIC_UPDATED_MARKER" }
        source.addView(child)
        val outgoing = ImageView(context)
        val incoming = ImageView(context)
        val pixels = bitmap(Color.GREEN)
        try {
            guard.initialize(outgoing)
            guard.initialize(incoming)
            guard.show(outgoing, PagePrivacySnapshot(pixels, false))
            guard.show(incoming, null)
            assertFalse(marker.isContentSensitive)
            child.contentSensitivity = View.CONTENT_SENSITIVITY_SENSITIVE
            guard.observeLiveContent(source, null, outgoing, incoming)
            assertTrue(marker.isContentSensitive)
            assertTrue(outgoing.isContentSensitive)
            assertTrue(incoming.isContentSensitive)
            source.removeView(child)
            guard.show(incoming, PagePrivacySnapshot(pixels, false))
            assertTrue("A previously cached non-sensitive page must not clear the live sensitivity latch", marker.isContentSensitive)
            guard.retire()
            assertTrue(host.indexOfChild(marker) >= 0)
            callbacks.single().invoke()
            assertEquals(-1, host.indexOfChild(marker))
        } finally {
            pixels.recycle()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun widgetFreeNonSensitiveSnapshotsDoNotKeepAProtectionGuard() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val host = FrameLayout(context)
        var scheduled = false
        val guard = PageSnapshotPrivacyGuard(host) { _, _ -> scheduled = true; true }
        val marker = requireNotNull(guard.marker)
        val outgoing = ImageView(context)
        val incoming = ImageView(context)
        guard.initialize(outgoing)
        guard.initialize(incoming)
        val pixels = bitmap(Color.GREEN)
        try {
            guard.show(outgoing, PagePrivacySnapshot(pixels, false))
            guard.show(incoming, null)
            assertFalse(marker.isContentSensitive)
            assertFalse(outgoing.isContentSensitive)
            assertFalse(incoming.isContentSensitive)
            guard.retire()
            assertFalse(scheduled)
            assertEquals(-1, host.indexOfChild(marker))
        } finally {
            pixels.recycle()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun neitherTheFrameNorTheTransactionAloneCanReleaseSensitivePixels() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for (frameFirst in listOf(true, false)) {
            val host = FrameLayout(context)
            lateinit var fence: PagePrivacyFrameFence
            val guard = PageSnapshotPrivacyGuard(host) { _, release ->
                fence = PagePrivacyFrameFence(release)
                true
            }
            val marker = requireNotNull(guard.marker)
            val pixels = bitmap(Color.RED)
            try {
                val incoming = ImageView(context)
                guard.show(incoming, PagePrivacySnapshot(pixels, true))
                guard.show(incoming, null)
                assertTrue("Clearing a cancelled preview must keep its sensitive frame protected", marker.isContentSensitive)
                guard.retire()
                if (frameFirst) fence.onFrameCommitted() else fence.onTransactionCommitted()
                assertTrue("One callback is not sufficient to expose the old frame", host.indexOfChild(marker) >= 0)
                assertTrue(marker.isContentSensitive)
                if (frameFirst) fence.onTransactionCommitted() else fence.onFrameCommitted()
                assertEquals(-1, host.indexOfChild(marker))
                fence.onFrameCommitted()
                fence.onTransactionCommitted()
                assertEquals(0, host.childCount)
            } finally {
                pixels.recycle()
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun unavailableFrameFenceFailsClosed() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val host = FrameLayout(context)
        val guard = PageSnapshotPrivacyGuard(host) { _, _ -> false }
        val marker = requireNotNull(guard.marker)
        val pixels = bitmap(Color.MAGENTA)
        try {
            val view = ImageView(context)
            guard.initialize(view)
            guard.show(view, PagePrivacySnapshot(pixels, true))
            guard.retire()
            assertTrue(host.indexOfChild(marker) >= 0)
            assertTrue(marker.isContentSensitive)
        } finally {
            pixels.recycle()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun overlappingTransitionsRetireOnlyTheirOwnGuard() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val host = FrameLayout(context)
        val completions = mutableListOf<() -> Unit>()
        val fence: (View, () -> Unit) -> Boolean = { _, complete -> completions += complete; true }
        val first = PageSnapshotPrivacyGuard(host, fence)
        val second = PageSnapshotPrivacyGuard(host, fence)
        val firstMarker = requireNotNull(first.marker)
        val secondMarker = requireNotNull(second.marker)
        val pixels = bitmap(Color.CYAN)
        try {
            first.show(ImageView(context), PagePrivacySnapshot(pixels, true))
            second.show(ImageView(context), PagePrivacySnapshot(pixels, true))
            first.retire()
            second.retire()
            assertEquals(2, completions.size)
            completions[0].invoke()
            assertEquals(-1, host.indexOfChild(firstMarker))
            assertTrue(host.indexOfChild(secondMarker) >= 0)
            assertTrue(secondMarker.isContentSensitive)
            completions[1].invoke()
            assertEquals(-1, host.indexOfChild(secondMarker))
        } finally {
            pixels.recycle()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun staleFrameCallbackCannotReleaseAReattachedGuard() {
        val completions = mutableListOf<() -> Unit>()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.findViewById<ViewGroup>(android.R.id.content)
                val host = FrameLayout(activity)
                root.addView(host, ViewGroup.LayoutParams(1, 1))
                val guard = PageSnapshotPrivacyGuard(host) { _, complete -> completions += complete; true }
                val marker = requireNotNull(guard.marker)
                val pixels = bitmap(Color.MAGENTA)
                try {
                    assertTrue(marker.isAttachedToWindow)
                    guard.show(ImageView(activity), PagePrivacySnapshot(pixels, true))
                    guard.retire()
                    assertEquals(1, completions.size)
                    root.removeView(host)
                    root.addView(host, ViewGroup.LayoutParams(1, 1))
                    assertEquals(2, completions.size)
                    completions[0].invoke()
                    assertTrue(host.indexOfChild(marker) >= 0)
                    assertTrue(marker.isContentSensitive)
                    completions[1].invoke()
                    assertEquals(-1, host.indexOfChild(marker))
                } finally {
                    root.removeView(host)
                    pixels.recycle()
                }
            }
        }
    }

    @Test
    @SdkSuppress(maxSdkVersion = 34)
    fun pre35TransitionsUseTheBitmapWithoutNewPlatformApis() = onMain {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val host = FrameLayout(context)
        val guard = PageSnapshotPrivacyGuard(host)
        val view = ImageView(context)
        val pixels = bitmap(Color.YELLOW)
        try {
            guard.initialize(view)
            guard.show(view, PagePrivacySnapshot(pixels, true))
            assertNull(guard.marker)
            assertNotNull(view.drawable)
            guard.retire()
            assertEquals(0, host.childCount)
        } finally {
            pixels.recycle()
        }
    }

    private fun bitmap(color: Int): Bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
        eraseColor(color)
    }

    private fun onMain(action: () -> Unit) {
        var result: Result<Unit>? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync { result = runCatching(action) }
        result!!.getOrThrow()
    }
}
