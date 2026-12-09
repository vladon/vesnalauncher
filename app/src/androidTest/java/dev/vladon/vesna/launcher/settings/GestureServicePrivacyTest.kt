package dev.vladon.vesna.launcher.settings

import android.content.ComponentName
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.accessibility.GestureAccessibilityService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

@RunWith(AndroidJUnit4::class)
class GestureServicePrivacyTest {
    @Test
    fun serviceCannotReadWindowContentOrReceiveAccessibilityEvents() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.packageManager
        val info = manager.getServiceInfo(
            ComponentName(context, GestureAccessibilityService::class.java),
            PackageManager.GET_META_DATA,
        )
        assertFalse(info.exported)
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", info.permission)
        val parser = requireNotNull(info.loadXmlMetaData(manager, "android.accessibilityservice"))
        try {
            var event = parser.eventType
            while (event != XmlPullParser.START_TAG && event != XmlPullParser.END_DOCUMENT) {
                event = parser.next()
            }
            assertEquals(XmlPullParser.START_TAG, event)
            assertEquals("accessibility-service", parser.name)
            val android = "http://schemas.android.com/apk/res/android"
            assertFalse(parser.getAttributeBooleanValue(android, "canRetrieveWindowContent", true))
            assertNull(parser.getAttributeValue(android, "accessibilityEventTypes"))
            assertNull(parser.getAttributeValue(android, "canRequestFilterKeyEvents"))
            assertNull(parser.getAttributeValue(android, "canPerformGestures"))
        } finally {
            parser.close()
        }
    }
}
