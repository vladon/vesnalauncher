package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.StyleSurface
import dev.vladon.vesna.launcher.settings.SurfaceStylePreferences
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

    @Test
    fun collectionCardsStayEmptyUntilPickedAndExposeExplicitItemActions() = withPreferences { preferences ->
        val requests = mutableListOf<FeedImageCollection>()
        val uri = Uri.parse("content://picker/images/one")
        val selections = FeedImageSelections(preferences, { true }, { true }, {})
        val opened = mutableListOf<Pair<Uri, String>>()
        val shared = mutableListOf<Pair<Uri, String>>()
        val removed = mutableListOf<Uri>()
        val cards = mutableMapOf<FeedImageCollection, FeedImageCollectionCard>()

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (collection in listOf(FeedImageCollection.PHOTOS, FeedImageCollection.SCREENSHOTS)) {
                cards[collection] = FeedImageCollectionCard(
                    context,
                    collection,
                    selections,
                    { requests += collection },
                    { image, label -> opened += image to label },
                    { image, label -> shared += image to label },
                    { image -> removed += image },
                    { _, _, _ -> null },
                )
                val card = requireNotNull(cards[collection])
                assertTrue(walk(card).filterIsInstance<android.widget.TextView>().any {
                    it.text == context.getString(R.string.feed_images_empty, context.getString(collection.titleRes))
                })
                walk(card).filterIsInstance<android.widget.TextView>().first {
                    it.text == context.getString(collection.addLabelRes)
                }.performClick()
            }
            assertEquals(listOf(FeedImageCollection.PHOTOS, FeedImageCollection.SCREENSHOTS), requests)

            selections.add(FeedImageCollection.PHOTOS, listOf(uri))
            for (collection in listOf(FeedImageCollection.PHOTOS, FeedImageCollection.SCREENSHOTS)) {
                cards[collection] = FeedImageCollectionCard(
                    context,
                    collection,
                    selections,
                    { requests += collection },
                    { image, label -> opened += image to label },
                    { image, label -> shared += image to label },
                    { image -> removed += image },
                    { _, _, _ -> null },
                )
            }
            val screenshots = requireNotNull(cards[FeedImageCollection.SCREENSHOTS])
            assertTrue(walk(screenshots).filterIsInstance<android.widget.TextView>().any {
                it.text == context.getString(R.string.feed_images_empty, context.getString(FeedImageCollection.SCREENSHOTS.titleRes))
            })

            val itemLabel = context.getString(FeedImageCollection.PHOTOS.itemLabelRes, 1)
            val photos = requireNotNull(cards[FeedImageCollection.PHOTOS])
            val width = (320 * context.resources.displayMetrics.density).toInt()
            photos.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            photos.layout(0, 0, photos.measuredWidth, photos.measuredHeight)
            walk(photos).first {
                it.contentDescription == context.getString(FeedImageCollection.PHOTOS.openLabelRes, itemLabel)
            }.performClick()
            walk(photos).first {
                it.contentDescription == context.getString(R.string.feed_image_share_item, itemLabel)
            }.performClick()
            walk(photos).first {
                it.contentDescription == context.getString(R.string.feed_image_remove_item, itemLabel)
            }.performClick()
        }

        val itemLabel = context.getString(FeedImageCollection.PHOTOS.itemLabelRes, 1)
        assertEquals(listOf(uri to itemLabel), opened)
        assertEquals(listOf(uri to itemLabel), shared)
        assertEquals(listOf(uri), removed)
    }

    @Test
    fun imageCollectionActionsMeetThemeAndLargeTextTargets() = withPreferences { preferences ->
        val uri = Uri.parse("content://picker/images/theme-target")
        val selections = FeedImageSelections(preferences, { true }, { true }, {})
        selections.add(FeedImageCollection.PHOTOS, listOf(uri))

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (nightMode in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                val configuration = Configuration(context.resources.configuration).apply {
                    uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
                    fontScale = 2f
                }
                val themedContext = context.createConfigurationContext(configuration)
                val card = FeedImageCollectionCard(
                    themedContext,
                    FeedImageCollection.PHOTOS,
                    selections,
                    {},
                    { _, _ -> },
                    { _, _ -> },
                    {},
                    { _, _, _ -> null },
                )
                card.applyFeedColors(FeedColors(themedContext, SurfaceStylePreferences(themedContext).get(StyleSurface.FEED)))
                val width = (320 * themedContext.resources.displayMetrics.density).toInt()
                card.measure(
                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                )
                card.layout(0, 0, card.measuredWidth, card.measuredHeight)

                val background = card.background as GradientDrawable
                val backgroundColor = background.color?.defaultColor
                    ?: throw AssertionError("Card background must have a solid color")
                for (textView in walk(card).filterIsInstance<android.widget.TextView>()) {
                    if (textView.visibility == View.VISIBLE && textView.text.isNotEmpty()) {
                        assertTrue(
                            "Text contrast ${ColorUtils.calculateContrast(textView.currentTextColor, backgroundColor)} is below 4.5",
                            ColorUtils.calculateContrast(textView.currentTextColor, backgroundColor) >= 4.5,
                        )
                    }
                }
                val density = themedContext.resources.displayMetrics.density
                for (view in walk(card).filter { it.isClickable }) {
                    assertTrue("Clickable view must be keyboard-focusable", view.isFocusable)
                    assertTrue("Clickable view is shorter than 48 dp", view.height >= 48 * density)
                }
            }
        }
    }

    private fun walk(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) {
                yieldAll(walk(root.getChildAt(index)))
            }
        }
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
