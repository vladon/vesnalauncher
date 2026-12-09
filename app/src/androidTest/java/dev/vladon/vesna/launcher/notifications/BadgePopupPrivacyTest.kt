package dev.vladon.vesna.launcher.notifications

import android.app.PendingIntent
import android.app.Presentation
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.ui.VesnaPopupMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.FutureTask

@RunWith(AndroidJUnit4::class)
class BadgePopupPrivacyTest {
    @Test
    fun profileInvalidationDismissesOpenPopupAndRejectsItsCapturedAction() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val unique = UUID.randomUUID().toString()
        val prefsName = "synthetic_badge_popup_$unique"
        val pending = PendingIntent.getBroadcast(
            context, 614, Intent("dev.vladon.vesna.synthetic.BADGE_CLICK.$unique").setPackage(context.packageName),
            PendingIntent.FLAG_IMMUTABLE,
        )
        pending.cancel()
        val message = BadgePopup("Synthetic personal", "Synthetic content", pending)
        val key = AppKey("qa.chatty", "Main", 7L)
        var revisions = 0
        var opened = false
        lateinit var popupScope: BadgePopupScope
        val cache = BadgeCache({ 7L }) {
            revisions++
            popupScope.dismiss()
        }
        popupScope = BadgePopupScope(object : BadgePopupSource {
            override val generation: Long get() = cache.generation
            override fun notifications(key: AppKey): List<BadgePopup> =
                cache.get(key.packageName to key.userSerial)?.popups.orEmpty()
        })
        val reader = ImageReader.newInstance(480, 800, PixelFormat.RGBA_8888, 3)
        try {
            reader.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(Looper.getMainLooper()))
            val displays = context.getSystemService(DisplayManager::class.java)
            val display = requireNotNull(displays.createVirtualDisplay(
                "synthetic-badge-popup-$unique", 480, 800, 160, reader.surface,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
            ))
            try {
                var presentation: Presentation? = null
                try {
                    lateinit var anchor: View
                    onMain {
                        val host = Presentation(context, display.display)
                        presentation = host
                        val fixtureContext = object : ContextWrapper(host.context) {
                            override fun getSharedPreferences(name: String, mode: Int) =
                                context.getSharedPreferences(prefsName, mode)
                        }
                        val root = FrameLayout(fixtureContext)
                        anchor = View(fixtureContext)
                        root.addView(anchor, FrameLayout.LayoutParams(64, 64, Gravity.CENTER))
                        host.setContentView(root)
                        host.show()
                        cache.replace(mapOf((key.packageName to key.userSerial) to BadgeData(1, popups = listOf(message))))
                    }
                    InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                    onMain {
                        val oldGeneration = cache.generation
                        val previousRevision = revisions
                        var dismissed = false
                        val menu = VesnaPopupMenu(anchor)
                        popupScope.addNotifications(menu, key) { opened = true }
                        menu.show { dismissed = true }
                        assertFalse("Synthetic notification popup failed to open", dismissed)
                        // A work-profile event invalidates the menu without deleting personal content.
                        cache.invalidate()
                        assertTrue(revisions > previousRevision)
                        assertTrue("Popup must be dismissed synchronously", dismissed)
                        assertEquals(listOf(message), cache.get(key.packageName to key.userSerial)?.popups)
                        popupScope.activate(key, 0, oldGeneration) { opened = true }
                        assertFalse("A stale popup action must not launch", opened)
                        popupScope.activate(key, 0, cache.generation) { opened = true }
                        assertTrue("A fresh eligible action must still work", opened)
                    }
                } finally {
                    onMain { presentation?.dismiss() }
                }
            } finally {
                display.release()
            }
        } finally {
            try {
                reader.setOnImageAvailableListener(null, null)
            } finally {
                try {
                    reader.close()
                } finally {
                    context.deleteSharedPreferences(prefsName)
                }
            }
        }
    }

    private fun onMain(block: () -> Unit) {
        val task = FutureTask { block() }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
        task.get()
    }
}
