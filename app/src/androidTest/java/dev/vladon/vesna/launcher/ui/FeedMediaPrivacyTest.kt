package dev.vladon.vesna.launcher.ui

import android.app.Presentation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.os.SystemClock
import android.util.SparseArray
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.notifications.NotificationListenerConnections
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedMediaPrivacyTest {
    @Test
    fun feedAppearanceDoesNotInterruptPlaybackSeekOrDrawerAppearance() = withFixture { f ->
        val player = f.player("Appearance track", playing = true)
        onMain {
            f.source.sessions = listOf(player.controller)
            val card = f.attach()
            val title = requireNotNull(card.text("Appearance track"))
            val artwork = card.walk().filterIsInstance<ImageView>().single()
            val drawable = artwork.drawable
            val pause = requireNotNull(card.text(f.context.getString(R.string.feed_media_pause)))
            val seek = card.walk().filterIsInstance<SeekBar>().single()
            seek.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY))
            seek.layout(0, 0, 200, 48)
            val down = SystemClock.uptimeMillis()
            seek.touch(down, MotionEvent.ACTION_DOWN, 20f)
            seek.touch(down, MotionEvent.ACTION_MOVE, 160f)
            val progress = seek.progress
            val listener = f.source.listener
            val observer = f.source.observer
            val callbacks = f.source.callbacks.toList()
            val queries = f.source.queries
            val colors = FeedColors(f.context, SurfaceStyle(surface = 0xfffe4e7f.toInt(), text = Color.BLACK, accent = Color.BLUE))
            card.applyFeedColors(colors)
            assertEquals(colors.card, (card.background as GradientDrawable).color!!.defaultColor)
            assertSame(title, card.text("Appearance track"))
            assertSame(drawable, artwork.drawable)
            assertSame(pause, card.text(f.context.getString(R.string.feed_media_pause)))
            assertSame(seek, card.walk().filterIsInstance<SeekBar>().single())
            assertEquals(progress, seek.progress)
            assertSame(listener, f.source.listener)
            assertSame(observer, f.source.observer)
            assertEquals(callbacks, f.source.callbacks)
            assertEquals(queries, f.source.queries)
            assertEquals(colors.text(Color.WHITE, colors.card), title.currentTextColor)
            val defaultColors = FeedColors(f.context, SurfaceStyle())
            card.applyFeedColors(defaultColors)
            assertEquals(defaultColors.card, (card.background as GradientDrawable).color!!.defaultColor)
            assertEquals(defaultColors.text(Color.WHITE, defaultColors.card), title.currentTextColor)
            assertSame(listener, f.source.listener)
            assertEquals(queries, f.source.queries)
            seek.touch(down, MotionEvent.ACTION_UP, 160f)
            f.host.removeView(card)

            val drawer = f.attach(inDrawer = true)
            val drawerTitle = requireNotNull(drawer.text("Appearance track"))
            val drawerFill = (drawer.background as GradientDrawable).color!!.defaultColor
            val drawerListener = f.source.listener
            val drawerQueries = f.source.queries
            drawer.applyFeedColors(colors)
            assertEquals(drawerFill, (drawer.background as GradientDrawable).color!!.defaultColor)
            assertEquals(Color.WHITE, drawerTitle.currentTextColor)
            assertSame(drawerTitle, drawer.text("Appearance track"))
            assertSame(drawerListener, f.source.listener)
            assertEquals(drawerQueries, f.source.queries)
        }
        player.fence()
        assertTrue(player.actions.any { it.startsWith("seek:") })
    }

    @Test
    fun replacementAndRemovalDuringSeekClearOldViewsAndRejectLateEvents() = withFixture { f ->
        val first = f.player("Private first", playing = true)
        val second = f.player("Personal second", playing = true)
        for (replacement in listOf(second, null)) {
            lateinit var card: FeedMediaCard
            onMain {
                f.source.sessions = listOf(first.controller)
                card = f.attach()
                val oldTitle = card.text("Private first")!!
                val oldArt = card.walk().filterIsInstance<ImageView>().single()
                val oldPause = card.text(f.context.getString(R.string.feed_media_pause))!!
                val oldPrevious = card.text(f.context.getString(R.string.feed_media_previous))!!
                val oldNext = card.text(f.context.getString(R.string.feed_media_next))!!
                val oldSearch = card.text(f.context.getString(R.string.feed_media_search))!!
                val oldShare = card.text(f.context.getString(R.string.feed_media_share))!!
                assertTrue(oldSearch.performClick())
                assertTrue(oldShare.performClick())
                assertEquals(2, f.context.started.size)
                f.context.started.clear()
                val oldSeek = card.walk().filterIsInstance<SeekBar>().single()
                oldSeek.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY))
                oldSeek.layout(0, 0, 200, 48)
                val down = SystemClock.uptimeMillis()
                val queriesBeforeDrag = f.source.queries
                oldSeek.touch(down, MotionEvent.ACTION_DOWN, 20f)
                oldSeek.touch(down, MotionEvent.ACTION_MOVE, 180f)
                assertTrue("Seek must have entered tracking", f.source.queries > queriesBeforeDrag)
                val oldListener = requireNotNull(f.source.listener)
                val oldCallbacks = f.source.callbacks.map { it.second }
                f.source.sessions = listOfNotNull(replacement?.controller)
                f.source.beforeSnapshot = {
                    assertEquals(0, card.childCount)
                    assertTrue(oldTitle.text.isNullOrEmpty())
                    assertNull(oldArt.drawable)
                    for (button in listOf(oldPause, oldPrevious, oldNext, oldSearch, oldShare)) {
                        assertFalse(button.performClick())
                    }
                }
                // The manager event's payload is deliberately stale; only the new snapshot is trusted.
                oldListener.onActiveSessionsChanged(listOf(first.controller))
                if (replacement == null) {
                    assertEquals(View.GONE, card.visibility)
                    assertEquals(0, card.childCount)
                } else {
                    assertNotNull(card.text("Personal second"))
                }
                val queriesAfterReplacement = f.source.queries
                oldListener.onActiveSessionsChanged(listOf(first.controller))
                oldCallbacks.forEach {
                    it.onMetadataChanged(first.session.controller.metadata)
                    it.onPlaybackStateChanged(first.session.controller.playbackState)
                    it.onSessionDestroyed()
                }
                assertEquals(queriesAfterReplacement, f.source.queries)
                oldSeek.touch(down, MotionEvent.ACTION_UP, 180f)
                assertTrue(f.context.started.isEmpty())
                f.host.removeView(card)
            }
            first.fence()
            assertTrue(first.actions.isEmpty())
        }
    }

    @Test
    fun removedSessionCannotReceiveAnyCapturedControlBeforeItsManagerEvent() = withFixture { f ->
        val player = f.player("Synthetic track", playing = true)
        onMain {
            f.source.sessions = listOf(player.controller)
            val card = f.attach()
            for (label in listOf(R.string.feed_media_pause, R.string.feed_media_previous,
                R.string.feed_media_next, R.string.feed_media_search, R.string.feed_media_share)) {
                f.source.sessions = listOf(player.controller)
                card.refresh()
                val title = card.text("Synthetic track")!!
                val button = card.text(f.context.getString(label))!!
                f.source.sessions = emptyList()
                assertTrue(button.performClick())
                assertEquals(View.GONE, card.visibility)
                assertTrue(title.text.isNullOrEmpty())
                assertTrue(f.context.started.isEmpty())
            }
            f.source.sessions = listOf(player.controller)
            card.refresh()
            val seek = card.walk().filterIsInstance<SeekBar>().single()
            seek.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY))
            seek.layout(0, 0, 200, 48)
            f.source.sessions = emptyList()
            val down = SystemClock.uptimeMillis()
            seek.touch(down, MotionEvent.ACTION_DOWN, 20f)
            seek.touch(down, MotionEvent.ACTION_MOVE, 180f)
            seek.touch(down, MotionEvent.ACTION_UP, 180f)
            assertEquals(View.GONE, card.visibility)
        }
        player.fence()
        assertTrue(player.actions.isEmpty())
    }

    @Test
    fun multipleSamePackageSessionsAndProfileChangesPreserveEligiblePersonalPlayback() = withFixture { f ->
        val personal = f.player("Personal track", playing = false)
        val other = f.player("Other session", playing = true)
        val workCandidate = f.player("Untrusted work payload", playing = true)
        onMain {
            f.source.sessions = listOf(personal.controller, other.controller)
            val card = f.attach()
            assertNotNull(card.text("Other session"))
            val oldOther = card.text("Other session")!!
            val personalCallback = f.source.callbacks.first { it.first.sessionToken == personal.controller.sessionToken }.second
            personal.setPlaying(true)
            other.setPlaying(false)
            personalCallback.onPlaybackStateChanged(personal.controller.playbackState)
            assertTrue(oldOther.text.isNullOrEmpty())
            assertNotNull(card.text("Personal track"))
            assertTrue(card.text(f.context.getString(R.string.feed_media_pause))!!.performClick())

            f.source.sessions = listOf(personal.controller)
            val actions = mutableListOf(Intent.ACTION_MANAGED_PROFILE_AVAILABLE, Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE,
                Intent.ACTION_MANAGED_PROFILE_ADDED, Intent.ACTION_MANAGED_PROFILE_REMOVED,
                Intent.ACTION_MANAGED_PROFILE_UNLOCKED, Intent.ACTION_USER_UNLOCKED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                actions.add(Intent.ACTION_PROFILE_ACCESSIBLE)
                actions.add(Intent.ACTION_PROFILE_INACCESSIBLE)
            }
            for (action in actions) {
                val displayed = card.text("Personal track")!!
                f.source.beforeSnapshot = { assertTrue(displayed.text.isNullOrEmpty()) }
                f.context.sendProfile(action)
                assertNotNull(card.text("Personal track"))
            }
            // A callback list is not a trusted snapshot, even for the same package.
            requireNotNull(f.source.listener).onActiveSessionsChanged(listOf(workCandidate.controller))
            assertNull(card.text("Untrusted work payload"))
            assertNotNull(card.text("Personal track"))
            assertTrue(card.text(f.context.getString(R.string.feed_media_pause))!!.performClick())
            f.context.options.edit().putStringSet(FeedMediaPreferences.EXCLUDED, setOf(personal.controller.packageName)).commit()
            assertEquals(View.GONE, card.visibility)
            assertNull(card.text("Personal track"))
            f.context.options.edit().putStringSet(FeedMediaPreferences.EXCLUDED, emptySet()).commit()
            assertNotNull(card.text("Personal track"))
        }
        personal.fence()
        other.fence()
        workCandidate.fence()
        assertEquals(listOf("pause", "pause"), personal.actions.toList())
        assertTrue(other.actions.isEmpty())
        assertTrue(workCandidate.actions.isEmpty())
    }

    @Test
    fun drawerOptionAndProfileEventsKeepOnlyFreshEligiblePlayback() = withFixture { f ->
        val player = f.player("Drawer personal", playing = true)
        onMain {
            f.source.sessions = listOf(player.controller)
            f.context.options.edit().putBoolean(FeedMediaPreferences.DRAWER, false).commit()
            val card = f.attach(inDrawer = true)
            assertEquals(View.GONE, card.visibility)
            assertEquals(0, f.source.queries)
            f.context.options.edit().putBoolean(FeedMediaPreferences.DRAWER, true).commit()
            assertNotNull(card.text("Drawer personal"))
            val oldTitle = card.text("Drawer personal")!!
            f.source.beforeSnapshot = { assertTrue(oldTitle.text.isNullOrEmpty()) }
            f.context.sendProfile(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            assertNotNull(card.text("Drawer personal"))
            assertTrue(card.text(f.context.getString(R.string.feed_media_pause))!!.performClick())
            val oldPause = card.text(f.context.getString(R.string.feed_media_pause))!!
            f.context.options.edit().putBoolean(FeedMediaPreferences.DRAWER, false).commit()
            assertEquals(View.GONE, card.visibility)
            assertFalse(oldPause.performClick())
            f.context.options.edit().putBoolean(FeedMediaPreferences.DRAWER, true).commit()
            assertNotNull(card.text("Drawer personal"))
        }
        player.fence()
        assertEquals(listOf("pause"), player.actions.toList())
    }

    @Test
    fun previewDetachAndReattachRequireFreshSnapshotAndNeverSaveMetadata() = withFixture { f ->
        val player = f.player("Preview secret", playing = false)
        onMain {
            f.context.options.edit().putBoolean(FeedMediaPreferences.FEED, false)
                .putBoolean(FeedMediaPreferences.DRAWER, false).commit()
            f.source.sessions = listOf(player.controller)
            val card = f.attach(preview = true)
            val title = card.text("Preview secret")!!
            val art = card.walk().filterIsInstance<ImageView>().single()
            title.id = View.generateViewId()
            title.setFreezesText(true)
            val state = SparseArray<Parcelable>()
            card.saveHierarchyState(state)
            assertEquals(0, state.size())
            val oldListener = requireNotNull(f.source.listener)
            val oldCallback = f.source.callbacks.single().second
            val oldReceiver = requireNotNull(f.context.profileReceiver)
            val oldObserver = requireNotNull(f.source.observer)
            f.host.removeView(card)
            assertEquals(0, card.childCount)
            assertTrue(title.text.isNullOrEmpty())
            assertNull(art.drawable)
            assertNull(f.source.listener)
            assertNull(f.context.profileReceiver)
            val queriesAfterDetach = f.source.queries
            oldListener.onActiveSessionsChanged(listOf(player.controller))
            oldCallback.onMetadataChanged(player.controller.metadata)
            oldCallback.onSessionDestroyed()
            assertEquals(queriesAfterDetach, f.source.queries)
            f.source.sessions = emptyList()
            f.source.beforeSnapshot = { assertEquals(0, card.childCount) }
            f.host.addView(card)
            assertNotNull(card.text(f.context.getString(R.string.feed_media_empty)))
            assertNull(card.text("Preview secret"))
            val queriesAfterReattach = f.source.queries
            oldReceiver.onReceive(f.context, Intent(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE))
            oldObserver(false)
            assertEquals(queriesAfterReattach, f.source.queries)
            assertEquals(View.VISIBLE, card.visibility)
            f.source.sessions = listOf(player.controller)
            requireNotNull(f.source.listener).onActiveSessionsChanged(emptyList())
            assertNotNull(card.text("Preview secret"))
            assertEquals(View.VISIBLE, card.visibility)
        }
    }

    @Test
    fun deniedSnapshotRemovesOldContentUntilAnAuthorizedRefresh() = withFixture { f ->
        val player = f.player("Revoked secret", playing = true)
        onMain {
            f.source.sessions = listOf(player.controller)
            val card = f.attach()
            val title = card.text("Revoked secret")!!
            val art = card.walk().filterIsInstance<ImageView>().single()
            val oldShare = card.text(f.context.getString(R.string.feed_media_share))!!
            val oldListener = requireNotNull(f.source.listener)
            val oldCallback = f.source.callbacks.single().second
            f.source.denied = true
            f.source.beforeSnapshot = {
                assertEquals(0, card.childCount)
                assertTrue(title.text.isNullOrEmpty())
                assertNull(art.drawable)
                assertFalse(oldShare.performClick())
            }
            f.context.sendProfile(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            assertNotNull(card.text(f.context.getString(R.string.feed_media_permission)))
            assertNull(card.text("Revoked secret"))
            assertNull(f.source.listener)
            oldListener.onActiveSessionsChanged(listOf(player.controller))
            oldCallback.onMetadataChanged(player.controller.metadata)
            assertNull(card.text("Revoked secret"))
            f.source.denied = false
            card.refresh()
            assertNotNull(card.text("Revoked secret"))
            assertTrue(f.context.started.isEmpty())
        }
    }

    @Test
    fun sameTokenStateAndCapabilityChangesCannotExecuteOldControls() = withFixture { f ->
        val player = f.player("Changing track", playing = true)
        onMain {
            f.source.sessions = listOf(player.controller)
            val card = f.attach(preview = true)
            val pause = card.text(f.context.getString(R.string.feed_media_pause))!!
            player.setPlaying(false)
            assertTrue(pause.performClick())
            assertNotNull(card.text(f.context.getString(R.string.feed_media_play)))

            player.setPlaying(true)
            card.refresh()
            val next = card.text(f.context.getString(R.string.feed_media_next))!!
            player.setPlaying(true, PlaybackState.ACTION_PLAY_PAUSE)
            assertTrue(next.performClick())
            assertNull(card.text(f.context.getString(R.string.feed_media_next)))

            player.setPlaying(true)
            card.refresh()
            val seek = card.walk().filterIsInstance<SeekBar>().single()
            seek.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY))
            seek.layout(0, 0, 200, 48)
            player.setDuration(20_000L)
            val down = SystemClock.uptimeMillis()
            seek.touch(down, MotionEvent.ACTION_DOWN, 20f)
            seek.touch(down, MotionEvent.ACTION_MOVE, 180f)
            seek.touch(down, MotionEvent.ACTION_UP, 180f)
            assertNotNull(card.text("Changing track"))
        }
        player.fence()
        assertTrue(player.actions.isEmpty())
    }

    @Test
    fun disconnectClearsImmediatelyAndOnlyReconnectRequeries() = withFixture { f ->
        val player = f.player("Disconnected secret", playing = true)
        onMain {
            f.source.sessions = listOf(player.controller)
            val card = f.attach()
            f.source.connections.update(true)
            val title = card.text("Disconnected secret")!!
            val art = card.walk().filterIsInstance<ImageView>().single()
            val pause = card.text(f.context.getString(R.string.feed_media_pause))!!
            val oldListener = requireNotNull(f.source.listener)
            val oldCallback = f.source.callbacks.single().second
            val queries = f.source.queries
            f.source.connections.update(false)
            assertEquals(queries, f.source.queries)
            assertEquals(View.GONE, card.visibility)
            assertEquals(0, card.childCount)
            assertTrue(title.text.isNullOrEmpty())
            assertNull(art.drawable)
            assertFalse(pause.performClick())
            oldListener.onActiveSessionsChanged(listOf(player.controller))
            oldCallback.onMetadataChanged(player.controller.metadata)
            f.context.options.edit().putBoolean(FeedMediaPreferences.SHARE, false).commit()
            assertEquals(queries, f.source.queries)
            f.source.beforeSnapshot = { assertEquals(0, card.childCount) }
            f.source.connections.update(true)
            assertNotNull(card.text("Disconnected secret"))
            f.host.removeView(card)
            val afterDetach = f.source.queries
            f.source.connections.update(false)
            f.source.connections.update(true)
            assertEquals(afterDetach, f.source.queries)
        }
        player.fence()
        assertTrue(player.actions.isEmpty())
    }

    @Test
    fun optionChangeClearsOldActionsBeforeRequery() = withFixture { f ->
        val player = f.player("Options secret", playing = true)
        onMain {
            f.source.sessions = listOf(player.controller)
            val card = f.attach()
            val oldTitle = card.text("Options secret")!!
            val oldShare = card.text(f.context.getString(R.string.feed_media_share))!!
            f.source.beforeSnapshot = {
                assertEquals(0, card.childCount)
                assertTrue(oldTitle.text.isNullOrEmpty())
                assertFalse(oldShare.performClick())
            }
            f.context.options.edit().putBoolean(FeedMediaPreferences.SHARE, false).commit()
            assertNotNull(card.text("Options secret"))
            assertNull(card.text(f.context.getString(R.string.feed_media_share)))
            assertTrue(f.context.started.isEmpty())
            val collapse = card.text(f.context.getString(R.string.feed_media_collapse))!!
            val backgroundChange = FutureTask {
                f.context.options.edit().putBoolean(FeedMediaPreferences.COMPACT, true).commit()
            }
            Thread(backgroundChange).start()
            assertTrue(backgroundChange.get(5, TimeUnit.SECONDS))
            assertTrue(collapse.performClick())
            assertTrue(f.context.options.getBoolean(FeedMediaPreferences.COMPACT, false))
            assertNotNull(card.text(f.context.getString(R.string.feed_media_expand)))
        }
    }

    private class Source : FeedMediaSessionSource {
        val connections = NotificationListenerConnections()
        var observer: ((Boolean) -> Unit)? = null
        override fun addConnectionObserver(observer: (Boolean) -> Unit) {
            this.observer = observer
            connections.add(observer)
        }
        override fun removeConnectionObserver(observer: (Boolean) -> Unit) {
            connections.remove(observer)
            if (this.observer === observer) this.observer = null
        }
        var sessions = emptyList<MediaController>()
        var listener: MediaSessionManager.OnActiveSessionsChangedListener? = null
        val callbacks = mutableListOf<Pair<MediaController, MediaController.Callback>>()
        var queries = 0
        var denied = false
        var beforeSnapshot: (() -> Unit)? = null
        override fun addListener(listener: MediaSessionManager.OnActiveSessionsChangedListener, handler: Handler) {
            this.listener = listener
        }
        override fun removeListener(listener: MediaSessionManager.OnActiveSessionsChangedListener) {
            if (this.listener === listener) this.listener = null
        }
        override fun snapshot(): List<MediaController> {
            queries++
            val before = beforeSnapshot
            beforeSnapshot = null
            before?.invoke()
            if (denied) throw SecurityException("synthetic revocation")
            return sessions
        }
        override fun registerCallback(controller: MediaController, callback: MediaController.Callback, handler: Handler) {
            callbacks.add(controller to callback)
        }
        override fun unregisterCallback(controller: MediaController, callback: MediaController.Callback) {
            callbacks.remove(controller to callback)
        }
    }

    private class TestContext(base: Context, private val prefix: String) : ContextWrapper(base) {
        val started = mutableListOf<Intent>()
        var profileReceiver: BroadcastReceiver? = null
        var profileFilter: IntentFilter? = null
        val options: SharedPreferences get() = getSharedPreferences("feed_media_options", Context.MODE_PRIVATE)
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            baseContext.getSharedPreferences("$prefix-$name", mode)
        override fun startActivity(intent: Intent) { started.add(intent) }
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, flags: Int): Intent? =
            remember(receiver, filter)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, permission: String?, handler: Handler?): Intent? =
            remember(receiver, filter)
        override fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter, permission: String?, handler: Handler?, flags: Int): Intent? =
            remember(receiver, filter)
        private fun remember(receiver: BroadcastReceiver?, filter: IntentFilter): Intent? {
            profileReceiver = receiver
            profileFilter = filter
            return null
        }
        override fun unregisterReceiver(receiver: BroadcastReceiver) {
            assertTrue(profileReceiver === receiver)
            profileReceiver = null
            profileFilter = null
        }
        fun sendProfile(action: String) {
            assertTrue(requireNotNull(profileFilter).hasAction(action))
            requireNotNull(profileReceiver).onReceive(this, Intent(action))
        }
    }

    private class Player(context: Context, title: String, playing: Boolean) {
        val actions = ConcurrentLinkedQueue<String>()
        private val fences = ConcurrentHashMap<String, CountDownLatch>()
        val session = MediaSession(context, "synthetic-${UUID.randomUUID()}")
        val controller: MediaController get() = session.controller
        init {
            session.setCallback(object : MediaSession.Callback() {
                override fun onPlay() { actions.add("play") }
                override fun onPause() { actions.add("pause") }
                override fun onSkipToPrevious() { actions.add("previous") }
                override fun onSkipToNext() { actions.add("next") }
                override fun onSeekTo(pos: Long) { actions.add("seek:$pos") }
                override fun onCustomAction(action: String, extras: Bundle?) { fences.remove(action)?.countDown() }
            }, Handler(Looper.getMainLooper()))
            val art = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
            session.setMetadata(MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Synthetic artist")
                .putString(MediaMetadata.METADATA_KEY_MEDIA_URI, "https://example.invalid/track")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 10_000L)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art).build())
            setPlaying(playing)
        }
        fun setPlaying(playing: Boolean, actions: Long = PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SEEK_TO) {
            session.setPlaybackState(PlaybackState.Builder().setActions(actions)
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    2_000L, 1f, SystemClock.elapsedRealtime()).build())
        }
        fun setDuration(duration: Long) {
            session.setMetadata(MediaMetadata.Builder(requireNotNull(controller.metadata))
                .putLong(MediaMetadata.METADATA_KEY_DURATION, duration).build())
        }
        fun fence() {
            val name = UUID.randomUUID().toString()
            val latch = CountDownLatch(1)
            fences[name] = latch
            controller.transportControls.sendCustomAction(name, null)
            assertTrue("Synthetic media callback did not reach its fence", latch.await(5, TimeUnit.SECONDS))
        }
    }

    private class Fixture(val context: TestContext, val host: LinearLayout, val source: Source) {
        val players = mutableListOf<Player>()
        fun player(title: String, playing: Boolean): Player = onMain {
            Player(context, title, playing).also { players.add(it) }
        }
        fun attach(preview: Boolean = false, inDrawer: Boolean = false): FeedMediaCard =
            FeedMediaCard(context, preview = preview, inDrawer = inDrawer, source = source, resolveSearch = { true }).also(host::addView)
    }

    private fun withFixture(block: (Fixture) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val base = instrumentation.targetContext
        val reader = ImageReader.newInstance(640, 480, PixelFormat.RGBA_8888, 2)
        val displayManager = base.getSystemService(DisplayManager::class.java)
        val display = displayManager.createVirtualDisplay("media-test-${UUID.randomUUID()}",
            640, 480, 160, reader.surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
            ?: run { reader.close(); error("Could not create synthetic presentation display") }
        val prefix = "media-test-${UUID.randomUUID()}"
        var presentation: Presentation? = null
        var fixture: Fixture? = null
        try {
            onMain {
                reader.setOnImageAvailableListener({ it.acquireLatestImage()?.close() }, Handler(Looper.getMainLooper()))
                val window = Presentation(base, display.display)
                presentation = window
                val context = TestContext(window.context, prefix)
                context.getSharedPreferences("feed_media_consent", Context.MODE_PRIVATE).edit().putBoolean("allowed", true).commit()
                context.options.edit().putBoolean(FeedMediaPreferences.FEED, true)
                    .putBoolean(FeedMediaPreferences.DRAWER, true).commit()
                val host = LinearLayout(context)
                fixture = Fixture(context, host, Source())
                window.setContentView(host)
                window.show()
            }
            instrumentation.waitForIdleSync()
            val ready = requireNotNull(fixture)
            onMain { assertTrue(ready.host.isAttachedToWindow) }
            block(ready)
        } finally {
            onMain {
                presentation?.dismiss()
                fixture?.players?.forEach { it.session.release() }
                reader.setOnImageAvailableListener(null, null)
            }
            display.release()
            reader.close()
            base.deleteSharedPreferences("$prefix-feed_media_consent")
            base.deleteSharedPreferences("$prefix-feed_media_options")
        }
    }

    private fun View.walk(): List<View> = listOf(this) +
        if (this is ViewGroup) (0 until childCount).flatMap { getChildAt(it).walk() } else emptyList()
    private fun View.text(value: String): TextView? = walk().filterIsInstance<TextView>().firstOrNull { it.text.toString() == value }
    private fun SeekBar.touch(down: Long, action: Int, x: Float) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, height / 2f, 0)
        try { onTouchEvent(event) } finally { event.recycle() }
    }

    companion object {
        private fun <T> onMain(block: () -> T): T {
            val task = FutureTask { block() }
            InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
            return task.get()
        }
    }
}
