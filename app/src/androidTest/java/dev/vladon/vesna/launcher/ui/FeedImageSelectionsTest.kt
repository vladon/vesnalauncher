package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class FeedImageSelectionsTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun persistsPickerUrisAndReleasesGrantOnlyAfterLastCollectionRemovesThem() = withPreferences { preferences ->
        val image = Uri.parse("content://picker/images/one")
        val released = mutableListOf<Uri>()
        val selections = FeedImageSelections(preferences, { it == image }, { true }, { released += it })

        assertEquals(FeedImageAddResult(1, 0, true), selections.add(FeedImageCollection.PHOTOS, listOf(image)))
        assertEquals(listOf(image), selections.load(FeedImageCollection.PHOTOS))
        assertEquals(FeedImageAddResult(1, 0, true), selections.add(FeedImageCollection.SCREENSHOTS, listOf(image)))
        assertTrue(selections.remove(FeedImageCollection.PHOTOS, image))
        assertTrue(released.isEmpty())
        assertTrue(selections.remove(FeedImageCollection.SCREENSHOTS, image))
        assertEquals(listOf(image), released)
    }

    @Test
    fun reselectingRevokedImageRestoresAccessWithoutDuplicatingIt() = withPreferences { preferences ->
        val image = Uri.parse("content://picker/images/revoked")
        val grants = mutableSetOf<Uri>()
        val selections = FeedImageSelections(preferences, { true }, { grants += it; true }, {})

        selections.add(FeedImageCollection.PHOTOS, listOf(image))
        grants.clear()

        val result = selections.add(FeedImageCollection.PHOTOS, listOf(image, image))

        assertTrue(image in grants)
        assertEquals(listOf(image), selections.load(FeedImageCollection.PHOTOS))
        assertEquals(0, result.added)
    }

    @Test
    fun rejectsNonImageAndNonContentUrisWithoutTakingGrants() = withPreferences { preferences ->
        var grantCalls = 0
        val image = Uri.parse("content://picker/images/one")
        val text = Uri.parse("content://picker/text/one")
        val file = Uri.parse("file:///tmp/photo.jpg")
        val selections = FeedImageSelections(preferences, { it == image }, { grantCalls++; true }, {})

        val result = selections.add(FeedImageCollection.PHOTOS, listOf(image, text, file))

        assertEquals(FeedImageAddResult(1, 2, true), result)
        assertEquals(1, grantCalls)
        assertEquals(listOf(image), selections.load(FeedImageCollection.PHOTOS))
    }

    @Test
    fun deniedGrantIsNotPersisted() = withPreferences { preferences ->
        val image = Uri.parse("content://picker/images/denied")
        val selections = FeedImageSelections(preferences, { true }, { false }, {})
        assertEquals(FeedImageAddResult(0, 1, true), selections.add(FeedImageCollection.PHOTOS, listOf(image)))
        assertTrue(selections.load(FeedImageCollection.PHOTOS).isEmpty())
    }

    @Test
    fun legacyPreviewReopensImageAfterBoundsOnlyDecode() {
        val bitmap = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888)
        val output = java.io.ByteArrayOutputStream()
        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
        bitmap.recycle()
        val bytes = output.toByteArray()

        val preview = requireNotNull(decodeFeedImagePreview(16, 8) { bytes.inputStream() })
        try {
            assertEquals(32, preview.width)
            assertEquals(16, preview.height)
        } finally {
            preview.recycle()
        }
        assertNull(decodeFeedImagePreview(16, 8) { null })
        assertNull(decodeFeedImagePreview(16, 8) { byteArrayOf(1, 2, 3).inputStream() })
    }

    @Test
    fun revokedDeletedOrLockedUriReadsReturnUnavailable() {
        val uri = Uri.parse("content://picker/images/unavailable")
        assertNull(loadFeedImageThumbnailSafely(uri, 64, 64) { _, _, _ -> throw SecurityException() })
        assertNull(loadFeedImageThumbnailSafely(uri, 64, 64) { _, _, _ -> throw java.io.FileNotFoundException() })
        assertNull(loadFeedImageThumbnailSafely(uri, 64, 64) { _, _, _ -> throw IllegalArgumentException() })
    }

    @Test
    fun pickerCancellationDoesNotChangeCollections() = withPreferences { preferences ->
        var grantCalls = 0
        val selections = FeedImageSelections(preferences, { true }, { grantCalls++; true }, {})

        assertEquals(FeedImageAddResult(0, 0, true), selections.add(FeedImageCollection.PHOTOS, emptyList()))
        assertTrue(selections.load(FeedImageCollection.PHOTOS).isEmpty())
        assertFalse(grantCalls > 0)
    }

    private inline fun withPreferences(block: (android.content.SharedPreferences) -> Unit) {
        val preferences = context.getSharedPreferences("feed_image_test_${UUID.randomUUID()}", Context.MODE_PRIVATE)
        try {
            block(preferences)
        } finally {
            preferences.edit().clear().commit()
        }
    }
}
