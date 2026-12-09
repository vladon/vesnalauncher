package dev.vladon.vesna.launcher.ui

import android.media.session.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedMediaCardTest {
    @Test fun `playing sessions win and ties use package and tag`() {
        val sessions = listOf(Triple(false, "a", "a"), Triple(true, "z", "a"), Triple(true, "b", "z"), Triple(true, "b", "a"))
        assertEquals(3, mediaSessionIndex(sessions))
        assertEquals(0, mediaSessionIndex(listOf(Triple(false, "a", "x"))))
        assertNull(mediaSessionIndex(emptyList()))
    }

    @Test fun `toggle only offers supported current action`() {
        assertFalse(mediaCanToggle(PlaybackState.ACTION_PLAY, true))
        assertFalse(mediaCanToggle(PlaybackState.ACTION_PAUSE, false))
        assertTrue(mediaCanToggle(PlaybackState.ACTION_PLAY, false))
        assertTrue(mediaCanToggle(PlaybackState.ACTION_PAUSE, true))
        assertTrue(mediaCanToggle(PlaybackState.ACTION_PLAY_PAUSE, true))
        assertTrue(mediaCanToggle(PlaybackState.ACTION_PLAY_PAUSE, false))
    }

    @Test fun `seek progress is bounded even for long media`() {
        assertEquals(0, mediaSeekProgress(-1, 100))
        assertEquals(0, mediaSeekProgress(5, 0))
        assertEquals(500, mediaSeekProgress(Long.MAX_VALUE / 2, Long.MAX_VALUE))
        assertEquals(1000, mediaSeekProgress(200, 100))
    }

    @Test fun `visibility respects surface and permission without showing paused sessions`() {
        assertFalse(mediaIsVisible(false, false, true, true))
        assertTrue(mediaIsVisible(false, true, false, false))
        assertTrue(mediaIsVisible(true, false, true, false))
        assertFalse(mediaIsVisible(true, false, false, false))
        assertTrue(mediaIsVisible(true, false, false, true))
    }

    @Test fun `excluded apps do not suppress other players`() {
        val excluded = setOf("player.blocked")
        assertFalse(mediaPackageAllowed("player.blocked", excluded))
        assertTrue(mediaPackageAllowed("player.other", excluded))
        assertTrue(mediaPackageAllowed("player.blocked", emptySet()))
    }
}
