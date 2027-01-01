package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedDestinationsCardTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun savesEditsSearchesAndRemovesNamedDestinations() {
        withStore { store ->
            assertTrue(store.load().isEmpty())
            assertTrue(store.add("Central Station"))
            assertTrue(store.add("Home"))
            assertFalse(store.add("central station"))
            val station = store.load().first()
            assertTrue(store.rename(station.id, "Main Station"))
            assertEquals("Main Station", store.load().first().name)

            var opened: FeedDestination? = null
            lateinit var card: FeedDestinationsCard
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                card = FeedDestinationsCard(
                    context = context,
                    store = store,
                    managing = false,
                    query = "station",
                    onNavigate = { opened = it },
                )
            }
            val labels = walk(card).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue("Main Station" in labels)
            assertFalse("Home" in labels)
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                assertTrue(walk(card).filterIsInstance<TextView>().single { it.text == "Main Station" }.performClick())
            }
            assertEquals("Main Station", opened?.name)
            assertTrue(store.remove(station.id))
            assertEquals(listOf("Home"), store.load().map { it.name })
        }
    }

    @Test
    fun emptyManagerOffersOnlyAnExplicitAddAction() {
        withStore { store ->
            lateinit var card: FeedDestinationsCard
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                card = FeedDestinationsCard(context, store, true, onNavigate = {})
            }
            val labels = walk(card).filterIsInstance<TextView>().map { it.text.toString() }
            assertTrue(context.getString(R.string.feed_destinations_empty) in labels)
            assertTrue(context.getString(R.string.feed_destination_add) in labels)
        }
    }

    @Test
    fun handoffUsesAUserEnteredGeoQueryWithoutLocationData() {
        val intent = savedDestinationIntent("Home & Garden")
        assertEquals(android.content.Intent.ACTION_VIEW, intent.action)
        assertEquals("geo:0,0?q=Home%20%26%20Garden", intent.dataString)
        assertTrue(intent.extras == null)
    }

    private inline fun withStore(block: (FeedDestinations) -> Unit) {
        val preferences = context.getSharedPreferences("feed_destinations_test_${UUID.randomUUID()}", Context.MODE_PRIVATE)
        try {
            block(FeedDestinations(preferences))
        } finally {
            preferences.edit().clear().commit()
        }
    }

    private fun walk(root: View): Sequence<View> = sequence {
        yield(root)
        if (root is ViewGroup) for (index in 0 until root.childCount) yieldAll(walk(root.getChildAt(index)))
    }
}
