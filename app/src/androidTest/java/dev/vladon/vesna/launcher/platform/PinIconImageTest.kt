package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Process
import android.os.UserManager
import android.util.Xml
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.data.BUILT_IN_ICON_NAMES
import dev.vladon.vesna.launcher.data.PIN_ICON_IMAGE_EDGE
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.encode
import dev.vladon.vesna.launcher.data.parsePinIconOverride
import java.io.StringReader
import java.util.Base64
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinIconImageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun exifIsAppliedAndAccessibleCropCoordinatesSelectRealPixels() {
        val stage = UUID.randomUUID().toString()
        val source = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)
        val paint = Paint().apply { color = Color.RED }
        canvas.drawRect(0f, 0f, 100f, 100f, paint)
        paint.color = Color.BLUE
        canvas.drawRect(100f, 0f, 200f, 100f, paint)
        val file = pinIconStageFile(context, stage)
        try {
            file.outputStream().use { assertTrue(source.compress(Bitmap.CompressFormat.JPEG, 100, it)) }
            ExifInterface(file.path).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
                saveAttributes()
            }
            val rotated = requireNotNull(decodeStagedPinIcon(context, stage))
            assertEquals(100, rotated.width)
            assertEquals(200, rotated.height)
            val encoded = requireNotNull(croppedPinIcon(rotated, 2f, .5f, 0f))
            val icon = parsePinIconOverride(encoded) as PinIconOverride.Image
            val bytes = Base64.getDecoder().decode(icon.base64)
            val image = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            assertEquals(PIN_ICON_IMAGE_EDGE, image.width)
            assertEquals(PIN_ICON_IMAGE_EDGE, image.height)
            val pixel = image.getPixel(image.width / 2, image.height / 2)
            assertTrue("The upper crop should retain the red half", Color.red(pixel) > 200 && Color.blue(pixel) < 60)
            image.recycle()
            rotated.recycle()
        } finally {
            source.recycle()
            deletePinIconStage(context, stage)
        }
    }

    @Test
    fun everyBuiltInChoicePersistsAndRendersRealArtwork() {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val artwork = PinIconArtwork(context)
        for (name in BUILT_IN_ICON_NAMES) {
            val choice = PinIconOverride.BuiltIn(name)
            val encoded = choice.encode()
            assertEquals(choice, parsePinIconOverride(encoded))
            val drawable = requireNotNull(artwork.resolve(encoded, serial))
            val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
            try {
                drawable.setBounds(0, 0, bitmap.width, bitmap.height)
                drawable.draw(Canvas(bitmap))
                val pixels = IntArray(bitmap.width * bitmap.height)
                bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                assertTrue("Built-in icon $name should render artwork", pixels.any { Color.alpha(it) != 0 })
            } finally {
                bitmap.recycle()
            }
        }
    }

    @Test
    fun realVectorAndAdaptiveDrawablesRenderWithinThePackBudget() {
        val vector = boundedPackXml(context, context.resources, R.drawable.ic_popup_info)
        val adaptive = boundedPackXml(context, context.resources, R.mipmap.ic_launcher)
        try {
            assertTrue(vector is BitmapDrawable)
            assertTrue(adaptive is BitmapDrawable)
            val vectorBitmap = (vector as BitmapDrawable).bitmap
            val adaptiveBitmap = (adaptive as BitmapDrawable).bitmap
            assertEquals(192, vectorBitmap.width)
            assertEquals(192, vectorBitmap.height)
            assertEquals(192, adaptiveBitmap.width)
            assertEquals(192, adaptiveBitmap.height)
        } finally {
            (vector as? BitmapDrawable)?.bitmap?.recycle()
            (adaptive as? BitmapDrawable)?.bitmap?.recycle()
        }
    }

    @Test
    fun packCatalogueIncludesOnlyDeclaredResolvableDrawableNames() {
        val xml = "<resources><category title='A'/><item drawable='first'/><item drawable='@drawable/second'/><item drawable='first'/><item drawable='missing'/></resources>"
        val parser = Xml.newPullParser().apply { setInput(StringReader(xml)) }
        val names = parsePackIconNames(parser) { name, _ ->
            name.removePrefix("@drawable/").takeIf { it == "first" || it == "second" }
        }
        assertEquals(listOf("first", "second"), names)
    }

    @Test
    fun rejectsCrossProfileUrisAndMissingOrMalformedResources() {
        val stage = UUID.randomUUID().toString()
        try {
            assertFalse(stagePinIcon(context, stage, Uri.parse("content://10@example.provider/image")))
            assertFalse(stagePinIcon(context, stage, Uri.parse("file:///sdcard/image.png")))
            assertNull(decodeStagedPinIcon(context, stage))
            assertNull(parsePinIconOverride("{\"type\":\"image\",\"data\":\"AAAA\"}"))
            assertNull(parsePinIconOverride("{\"type\":\"app\",\"package\":\"com.example\",\"class\":\"Main\",\"user\":10}"))
            assertNull(packDrawable(context, "missing.icon.pack", "icon"))
            assertNull(personalActivityIcon(context, "missing.application", "missing.application.Main"))
            assertNotNull(builtInIcon(context, "clock"))
        } finally {
            deletePinIconStage(context, stage)
        }
    }

    @Suppress("DEPRECATION")
    @Test
    fun noStorageOrBroadPackagePermissionsAreRequested() {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        val permissions = info.requestedPermissions.orEmpty().toSet()
        assertTrue(permissions.intersect(setOf(
            "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO",
            "android.permission.QUERY_ALL_PACKAGES",
        )).isEmpty())
    }
}
