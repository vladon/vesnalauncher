package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import java.util.ArrayDeque
import java.util.UUID
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedCardsSaveTest {
    private val oldCard = FeedCard("Old", listOf(AppKey("old", "Main", 10, "old-action")))
    private val newCard = FeedCard("New", listOf(AppKey("new", "Main", 20, "new-action")), hours = FeedCardHours(1320, 360))

    @Test
    fun successfulSavePersistsActionsAndFeaturedWithoutChangingUsage() = withPreferences { stored ->
        assertTrue(stored.edit().putString("usage", "history").commit())
        val card = oldCard.copy(featured = newCard.actions.single())
        assertTrue(FeedCards(stored).save(listOf(card)))
        assertEquals(listOf(card), FeedCards(stored).load())
        assertEquals("history", stored.getString("usage", null))
        assertTrue(FeedCards(stored).save(emptyList()))
        assertEquals(emptyList<FeedCard>(), FeedCards(stored).load())
    }

    @Test
    fun savesBooleanNetworkConditionsWithoutPersistingNames() = withPreferences { stored ->
        val widget = FeedCardWidget(321, "fixture.widget", "fixture.widget.Provider", 0L)
        val card = oldCard.copy(
            conditions = FeedCardConditions(wifiConnected = true, bluetoothConnected = true),
            widget = widget,
        )

        assertTrue(FeedCards(stored).save(listOf(card)))

        val loaded = FeedCards(stored).load().single()
        assertTrue(loaded.conditions.wifiConnected)
        assertTrue(loaded.conditions.bluetoothConnected)
        assertEquals(widget, loaded.widget)
        val json = stored.getString("cards", null).orEmpty()
        assertFalse(json.contains("networkName"))
        assertFalse(json.contains("wifiNetwork"))
        assertFalse(json.contains("bluetoothDevice"))
        assertFalse(json.contains("deviceName"))
    }

    @Test
    fun failedWriteRestoresExistingCardsAndOtherPreferences() = withPreferences { stored ->
        assertTrue(FeedCards(stored).save(listOf(oldCard)))
        assertTrue(stored.edit().putString("usage", "history").commit())
        val before = stored.getString("cards", null)
        val failing = FaultyPreferences(stored, Outcome.FAIL)
        val store = FeedCards(failing)

        assertFalse(store.save(listOf(newCard)))
        assertEquals(listOf(oldCard), store.load())
        assertEquals(before, stored.getString("cards", null))
        assertEquals("history", stored.getString("usage", null))
        assertTrue(store.recoveryCards().isEmpty())
        assertTrue(store.recoverFailedSave())
    }

    @Test
    fun failedFirstSaveRestoresAbsentCardsKey() = withPreferences { stored ->
        val store = FeedCards(FaultyPreferences(stored, Outcome.FAIL))
        assertFalse(store.save(listOf(newCard)))
        assertFalse(stored.contains("cards"))
        assertEquals(emptyList<FeedCard>(), store.load())
    }

    @Test
    fun uncertainRollbackRetainsBothPinSetsAndBlocksNewSavesUntilRecovered() = withPreferences { stored ->
        assertTrue(FeedCards(stored).save(listOf(oldCard)))
        val before = stored.getString("cards", null)
        val failing = FaultyPreferences(stored, Outcome.FAIL, Outcome.FAIL, Outcome.FAIL)
        val store = FeedCards(failing)

        assertFalse(store.save(listOf(newCard)))
        val reopened = FeedCards(failing)
        assertEquals(listOf(oldCard), reopened.load())
        assertEquals(listOf(oldCard, newCard), reopened.recoveryCards())
        assertFalse(reopened.save(emptyList()))
        assertEquals(listOf(oldCard, newCard), store.recoveryCards())
        assertTrue(reopened.recoverFailedSave())
        assertEquals(before, stored.getString("cards", null))
        assertEquals(listOf(oldCard), store.load())
        assertEquals(listOf(oldCard, newCard), store.recoveryCards())
        assertTrue(reopened.save(emptyList()))
        assertEquals(emptyList<FeedCard>(), reopened.load())
        assertEquals(listOf(oldCard, newCard), store.recoveryCards())
    }

    @Test
    fun interruptedSaveCanRestartFromEitherDurableCardState() {
        for (outcome in listOf(Outcome.FAIL, Outcome.FAIL_AFTER_DISK)) {
            withPreferences { stored ->
                assertTrue(FeedCards(stored).save(listOf(oldCard)))
                val failing = FaultyPreferences(stored, outcome, Outcome.FAIL)
                val store = FeedCards(failing)

                assertFalse(store.save(listOf(newCard)))
                assertEquals(listOf(oldCard), store.load())
                assertEquals(listOf(oldCard, newCard), store.recoveryCards())

                // Independent preferences model a process restart from the selected durable snapshot.
                withPreferences { restarted ->
                    assertTrue(restarted.edit().putString("cards", failing.durableCards).commit())
                    val fresh = FeedCards(restarted)
                    val expected = if (outcome == Outcome.FAIL) oldCard else newCard
                    assertEquals(listOf(expected), fresh.load())
                    assertTrue(fresh.recoveryCards().isEmpty())
                }
            }
        }
    }

    @Test
    fun exceptionsPreserveOriginalErrorAndUncertainRollbackPins() = withPreferences { stored ->
        assertTrue(FeedCards(stored).save(listOf(oldCard)))
        val failing = FaultyPreferences(stored, Outcome.THROW, Outcome.THROW)
        val store = FeedCards(failing)

        try {
            store.save(listOf(newCard))
            fail("Expected save failure")
        } catch (failure: IllegalStateException) {
            assertSame(failing.thrown[0], failure)
            assertSame(failing.thrown[1], failure.suppressed.single())
        }
        assertEquals(listOf(oldCard), store.load())
        assertEquals(listOf(oldCard, newCard), store.recoveryCards())
        assertTrue(store.recoverFailedSave())
        assertEquals(listOf(oldCard), FeedCards(failing).load())
        assertEquals(listOf(oldCard, newCard), store.recoveryCards())
    }

    @Test
    fun malformedExistingCardsAreNotOverwritten() = withPreferences { stored ->
        val malformed = "[{\"name\":\"broken\"}]"
        assertTrue(stored.edit().putString("cards", malformed).commit())
        try {
            FeedCards(stored).save(listOf(newCard))
            fail("Expected malformed card data to be rejected")
        } catch (expected: JSONException) {
            // Malformed existing data must not be overwritten.
        }
        assertEquals(malformed, stored.getString("cards", null))
    }

    private inline fun withPreferences(block: (SharedPreferences) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "feed-card-save-${UUID.randomUUID()}"
        val stored = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        try {
            block(stored)
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    private enum class Outcome { FAIL, FAIL_AFTER_DISK, THROW }

    private class FaultyPreferences(
        private val stored: SharedPreferences,
        vararg failures: Outcome,
    ) : SharedPreferences by stored {
        private val failures = ArrayDeque(failures.toList())
        val thrown = mutableListOf<IllegalStateException>()
        var durableCards: String? = stored.getString("cards", null)
            private set

        override fun edit(): SharedPreferences.Editor {
            val editor = stored.edit()
            return object : SharedPreferences.Editor by editor {
                override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                    editor.putString(key, value)
                    return this
                }

                override fun remove(key: String?): SharedPreferences.Editor {
                    editor.remove(key)
                    return this
                }

                override fun commit(): Boolean = when (failures.pollFirst()) {
                    Outcome.FAIL -> {
                        editor.apply()
                        false
                    }
                    Outcome.FAIL_AFTER_DISK -> {
                        editor.apply()
                        durableCards = stored.getString("cards", null)
                        false
                    }
                    Outcome.THROW -> {
                        editor.apply()
                        throw IllegalStateException("Simulated preference failure").also { thrown += it }
                    }
                    null -> editor.commit().also { if (it) durableCards = stored.getString("cards", null) }
                }
            }
        }
    }
}
