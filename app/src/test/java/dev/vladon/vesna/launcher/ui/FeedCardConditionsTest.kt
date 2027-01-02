package dev.vladon.vesna.launcher.ui

import dev.vladon.vesna.launcher.apps.AppKey
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedCardConditionsTest {
    private val now = ZonedDateTime.of(LocalDate.of(2024, 1, 8), LocalTime.NOON, ZoneId.of("UTC"))

    @Test
    fun everyConfiguredConnectionMustBeActive() {
        val onlyWifi = FeedCardConditions(wifiConnected = true)
        val both = FeedCardConditions(wifiConnected = true, bluetoothConnected = true)

        assertTrue(onlyWifi.matches(FeedCardConnectionState(wifiConnected = true)))
        assertFalse(onlyWifi.matches(FeedCardConnectionState(wifiConnected = false)))
        assertFalse(both.matches(FeedCardConnectionState(wifiConnected = false, bluetoothConnected = true)))
        assertFalse(
            both.matches(
                FeedCardConnectionState(
                    wifiConnected = true,
                    bluetoothConnected = null,
                    bluetoothPermissionGranted = false,
                ),
            ),
        )
        assertFalse(
            both.matches(
                FeedCardConnectionState(
                    wifiConnected = true,
                    bluetoothConnected = null,
                    bluetoothPermissionGranted = true,
                ),
            ),
        )
        assertFalse(both.matches(FeedCardConnectionState(wifiConnected = true, bluetoothConnected = false)))
        assertTrue(both.matches(FeedCardConnectionState(wifiConnected = true, bluetoothConnected = true)))
    }

    @Test
    fun scheduleAndConnectionsMustBothMatch() {
        val card = FeedCard(
            "Commute",
            emptyList(),
            hours = FeedCardHours(540, 1020, setOf(DayOfWeek.MONDAY)),
            conditions = FeedCardConditions(wifiConnected = true, bluetoothConnected = true),
        )
        val bothConnectedState = FeedCardConnectionState(wifiConnected = true, bluetoothConnected = true)

        assertFalse(card.visibleAt(now, FeedCardConnectionState(wifiConnected = true, bluetoothConnected = false)))
        assertTrue(card.visibleAt(now, bothConnectedState))
        assertFalse(card.visibleAt(now.plusDays(1), bothConnectedState))
    }

    @Test
    fun explicitCardSearchStillFindsInactiveConditions() {
        val card = FeedCard(
            "Commute",
            listOf(AppKey("maps", "Main")),
            conditions = FeedCardConditions(wifiConnected = true, bluetoothConnected = true),
        )
        val unavailable = FeedCardConnectionState(wifiConnected = false, bluetoothConnected = null)

        assertFalse(card.visibleForQuery("", now, unavailable))
        assertTrue(card.visibleForQuery("commute", now, unavailable))
    }
}
