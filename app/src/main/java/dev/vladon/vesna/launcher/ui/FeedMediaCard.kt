package dev.vladon.vesna.launcher.ui

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.os.SystemClock
import android.provider.Settings
import android.util.SparseArray
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.notifications.VesnaNotificationListener

internal fun mediaSessionIndex(states: List<Triple<Boolean, String, String>>): Int? =
    states.indices.minWithOrNull(compareBy<Int>({ !states[it].first }, { states[it].second }, { states[it].third }))

internal fun mediaCanToggle(actions: Long, playing: Boolean): Boolean =
    actions and (PlaybackState.ACTION_PLAY_PAUSE or if (playing) PlaybackState.ACTION_PAUSE else PlaybackState.ACTION_PLAY) != 0L

internal fun mediaSeekProgress(position: Long, duration: Long): Int =
    if (duration <= 0 || position < 0) 0 else (position.coerceAtMost(duration).toDouble() / duration * 1000).toInt()

internal interface FeedMediaSessionSource {
    fun addListener(listener: MediaSessionManager.OnActiveSessionsChangedListener, handler: Handler)
    fun removeListener(listener: MediaSessionManager.OnActiveSessionsChangedListener)
    fun snapshot(): List<MediaController>
    fun addConnectionObserver(observer: (Boolean) -> Unit) = VesnaNotificationListener.addConnectionObserver(observer)
    fun removeConnectionObserver(observer: (Boolean) -> Unit) = VesnaNotificationListener.removeConnectionObserver(observer)
    fun registerCallback(controller: MediaController, callback: MediaController.Callback, handler: Handler) =
        controller.registerCallback(callback, handler)
    fun unregisterCallback(controller: MediaController, callback: MediaController.Callback) =
        controller.unregisterCallback(callback)
}

private class CurrentUserMediaSessions(context: Context) : FeedMediaSessionSource {
    private val manager = requireNotNull(context.getSystemService(MediaSessionManager::class.java))
    private val listenerComponent = ComponentName(context, VesnaNotificationListener::class.java)

    override fun addListener(listener: MediaSessionManager.OnActiveSessionsChangedListener, handler: Handler) =
        manager.addOnActiveSessionsChangedListener(listener, listenerComponent, handler)
    override fun removeListener(listener: MediaSessionManager.OnActiveSessionsChangedListener) =
        manager.removeOnActiveSessionsChangedListener(listener)
    override fun snapshot(): List<MediaController> = manager.getActiveSessions(listenerComponent)
}

internal class FeedMediaCard(
    context: Context,
    private val inDrawer: Boolean = false,
    private val preview: Boolean = false,
    private val source: FeedMediaSessionSource = CurrentUserMediaSessions(context),
    private val resolveSearch: (Intent) -> Boolean = { it.resolveActivity(context.packageManager) != null },
) : LinearLayout(context) {
    private val preferences = context.getSharedPreferences("feed_media_consent", Context.MODE_PRIVATE)
    private val options = FeedMediaPreferences(context)
    private var optionsChanged: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private val handler = Handler(Looper.getMainLooper())
    private var generation = 0L
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var listening = false
    private val registrations = mutableListOf<Pair<MediaController, MediaController.Callback>>()
    private var selected: MediaController? = null
    private var dragging = false
    private var seekBar: SeekBar? = null
    private var ticker: Runnable? = null
    private var listenerConnected: Boolean? = null
    private var lifecycleGeneration = 0L
    private var connectionObserver: ((Boolean) -> Unit)? = null
    private var profileReceiver: BroadcastReceiver? = null
    private var feedColors: FeedColors? = null

    init {
        orientation = VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = GradientDrawable().apply { setColor(0xff101f5b.toInt()); cornerRadius = dp(16).toFloat() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val lifecycle = ++lifecycleGeneration
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (isAttachedToWindow && lifecycleGeneration == lifecycle) refresh()
            }
        }
        profileReceiver = receiver
        val observer: (Boolean) -> Unit = { connected ->
            if (isAttachedToWindow && lifecycleGeneration == lifecycle) {
                listenerConnected = connected
                if (connected) {
                    refresh()
                } else {
                    stopListening()
                    visibility = View.GONE
                }
            }
        }
        connectionObserver = observer
        val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            if (isAttachedToWindow && lifecycleGeneration == lifecycle) refresh()
        }
        optionsChanged = preferenceListener
        options.values.registerOnSharedPreferenceChangeListener(preferenceListener)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
            addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
            addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
            addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
            addAction(Intent.ACTION_USER_UNLOCKED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                addAction(Intent.ACTION_PROFILE_ACCESSIBLE)
                addAction(Intent.ACTION_PROFILE_INACCESSIBLE)
            }
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        source.addConnectionObserver(observer)
        refresh()
    }

    override fun onDetachedFromWindow() {
        lifecycleGeneration++
        stopListening()
        listenerConnected = null
        optionsChanged?.let(options.values::unregisterOnSharedPreferenceChangeListener)
        optionsChanged = null
        connectionObserver?.let(source::removeConnectionObserver)
        connectionObserver = null
        profileReceiver?.let(context::unregisterReceiver)
        profileReceiver = null
        super.onDetachedFromWindow()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) refresh()
    }

    // Media metadata must not enter or return from view hierarchy state.
    override fun dispatchSaveInstanceState(container: SparseArray<Parcelable>) {}
    override fun dispatchRestoreInstanceState(container: SparseArray<Parcelable>) {}

    internal fun applyFeedColors(colors: FeedColors) {
        if (inDrawer) return
        feedColors = colors
        (background as GradientDrawable).setColor(colors.card)
        fun paint(view: View) {
            if (view is TextView) view.setTextColor(foreground(view.isClickable))
            if (view is SeekBar) {
                val tint = ColorStateList.valueOf(foreground(true))
                view.progressTintList = tint
                view.thumbTintList = tint
            }
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) paint(view.getChildAt(index))
            }
        }
        paint(this)
    }

    private fun foreground(action: Boolean): Int {
        val colors = feedColors ?: return Color.WHITE
        val background = colors.card
        return if (action && colors.hasCustomAccent) colors.accent(background)
        else colors.text(Color.WHITE, background)
    }

    fun refresh() {
        if (!isAttachedToWindow) return
        stopListening()
        if (listenerConnected == false) {
            visibility = View.GONE
            return
        }
        if (!preview && !options.enabled(if (inDrawer) FeedMediaPreferences.DRAWER else FeedMediaPreferences.FEED)) {
            visibility = View.GONE
            return
        }
        visibility = View.VISIBLE
        if (!preferences.getBoolean("allowed", false)) {
            showMessage(R.string.feed_media_consent, R.string.feed_media_allow) {
                preferences.edit().putBoolean("allowed", true).apply()
                refresh()
            }
            return
        }
        val currentGeneration = generation
        val listener = MediaSessionManager.OnActiveSessionsChangedListener {
            if (isAttachedToWindow && listening && generation == currentGeneration) refresh()
        }
        sessionsListener = listener
        try {
            source.addListener(listener, handler)
            listening = true
            val sessions = eligibleSessions(source.snapshot())
            selected = chooseSession(sessions)
            val token = selected?.sessionToken
            if (token != null) {
                sessions.forEach { controller ->
                    val callback = object : MediaController.Callback() {
                        override fun onPlaybackStateChanged(state: PlaybackState?) = sessionChanged()
                        override fun onMetadataChanged(metadata: MediaMetadata?) = sessionChanged()
                        override fun onSessionDestroyed() = sessionChanged()
                        private fun sessionChanged() {
                            if (isCurrent(currentGeneration, token)) refresh()
                        }
                    }
                    source.registerCallback(controller, callback, handler)
                    registrations.add(controller to callback)
                }
            }
            val playing = selected?.playbackState?.state == PlaybackState.STATE_PLAYING
            visibility = if (mediaIsVisible(options.enabled(if (inDrawer) FeedMediaPreferences.DRAWER else FeedMediaPreferences.FEED), preview, false, playing)) View.VISIBLE else View.GONE
            if (visibility == View.VISIBLE) renderSession(currentGeneration)
            if (playing && token != null && visibility == View.VISIBLE) {
                val task = object : Runnable {
                    override fun run() {
                        if (isCurrent(currentGeneration, token) && !dragging &&
                            selected?.playbackState?.state == PlaybackState.STATE_PLAYING) {
                            updateProgress()
                            handler.postDelayed(this, 1000)
                        }
                    }
                }
                ticker = task
                handler.postDelayed(task, 1000)
            }
        } catch (_: SecurityException) {
            stopListening()
            showMessage(R.string.feed_media_permission, R.string.feed_media_open_settings) {
                launch(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    private fun stopListening() {
        generation++
        ticker?.let(handler::removeCallbacks)
        ticker = null
        dragging = false
        seekBar = null
        selected = null
        clearViews(this)
        removeAllViews()
        val oldListener = sessionsListener
        sessionsListener = null
        val wasListening = listening
        listening = false
        if (wasListening && oldListener != null) source.removeListener(oldListener)
        registrations.forEach { (controller, callback) -> source.unregisterCallback(controller, callback) }
        registrations.clear()
    }

    private fun clearViews(view: View) {
        view.setOnClickListener(null)
        if (view is SeekBar) view.setOnSeekBarChangeListener(null)
        if (view is ImageView) view.setImageDrawable(null)
        if (view is TextView) view.text = null
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) clearViews(view.getChildAt(index))
        }
    }

    private fun eligibleSessions(sessions: List<MediaController>): List<MediaController> {
        val excluded = options.excluded()
        return sessions.filter { mediaPackageAllowed(it.packageName, excluded) }
    }

    private fun chooseSession(sessions: List<MediaController>): MediaController? =
        mediaSessionIndex(sessions.map {
            Triple(it.playbackState?.state == PlaybackState.STATE_PLAYING, it.packageName, it.sessionToken.hashCode().toUInt().toString().padStart(10, '0'))
        })?.let { sessions[it] }

    private fun isCurrent(currentGeneration: Long, token: MediaSession.Token): Boolean =
        isAttachedToWindow && listening && generation == currentGeneration && selected?.sessionToken == token

    private inline fun withCurrent(currentGeneration: Long, token: MediaSession.Token, action: (MediaController) -> Unit) {
        if (!isCurrent(currentGeneration, token)) return
        val current = try {
            chooseSession(eligibleSessions(source.snapshot()))
        } catch (_: SecurityException) {
            refresh()
            return
        }
        val enabled = options.enabled(if (inDrawer) FeedMediaPreferences.DRAWER else FeedMediaPreferences.FEED)
        if (current == null || current.sessionToken != token ||
            !mediaIsVisible(enabled, preview, false, current.playbackState?.state == PlaybackState.STATE_PLAYING)) {
            refresh()
            return
        }
        if (isCurrent(currentGeneration, token)) action(current)
    }

    private inline fun withTransport(
        currentGeneration: Long,
        token: MediaSession.Token,
        actionFlag: Long,
        action: MediaController.TransportControls.() -> Unit,
    ) {
        withCurrent(currentGeneration, token) { current ->
            if ((current.playbackState?.actions ?: 0L) and actionFlag != 0L) {
                current.transportControls.action()
            } else {
                refresh()
            }
        }
    }

    private inline fun withSeek(
        currentGeneration: Long,
        token: MediaSession.Token,
        duration: Long,
        action: (MediaController) -> Unit,
    ) {
        withCurrent(currentGeneration, token) { current ->
            val state = current.playbackState
            if (state != null && state.position >= 0 &&
                state.actions and PlaybackState.ACTION_SEEK_TO != 0L &&
                current.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) == duration) {
                action(current)
            } else {
                refresh()
            }
        }
    }

    private fun showMessage(message: Int, action: Int, onClick: () -> Unit) {
        removeAllViews()
        addView(label(context.getString(R.string.feed_media_title), 18f, true))
        addView(label(context.getString(message), 14f).apply { setPadding(0, dp(10), 0, dp(8)) })
        addView(button(context.getString(action), onClick).apply { gravity = Gravity.START or Gravity.CENTER_VERTICAL })
    }

    private fun renderSession(currentGeneration: Long) {
        seekBar = null
        removeAllViews()
        val compact = options.enabled(FeedMediaPreferences.COMPACT)
        val heading = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(label(context.getString(R.string.feed_media_title), 18f, true), LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        selected?.sessionToken?.let { token ->
            heading.addView(button(context.getString(if (compact) R.string.feed_media_expand else R.string.feed_media_collapse)) {
                withCurrent(currentGeneration, token) {
                    if (options.enabled(FeedMediaPreferences.COMPACT) != compact) {
                        refresh()
                    } else {
                        options.set(FeedMediaPreferences.COMPACT, !compact)
                    }
                }
            })
        }
        addView(heading)
        val controller = selected
        if (controller == null) {
            addView(label(context.getString(R.string.feed_media_empty), 14f).apply { setPadding(0, dp(12), 0, 0) })
            return
        }
        val token = controller.sessionToken
        val metadata = controller.metadata
        val state = controller.playbackState
        val actions = state?.actions ?: 0L
        val playing = state?.state == PlaybackState.STATE_PLAYING
        val content = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(12), 0, dp(8)) }
        val art = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        if (art != null && !compact) content.addView(ImageView(context).apply {
            setImageBitmap(art)
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LayoutParams(dp(64), dp(64)).apply { marginEnd = dp(12) })
        val text = LinearLayout(context).apply { orientation = VERTICAL }
        text.addView(label(metadata?.getText(MediaMetadata.METADATA_KEY_TITLE)?.toString()?.takeIf { it.isNotBlank() }
            ?: context.getString(R.string.feed_media_unknown_title), 16f, true))
        metadata?.getText(MediaMetadata.METADATA_KEY_ARTIST)?.takeIf { !compact && it.isNotBlank() }?.let {
            text.addView(label(it.toString(), 14f))
        }
        content.addView(text, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (mediaCanToggle(actions, playing)) content.addView(button(context.getString(if (playing) R.string.feed_media_pause else R.string.feed_media_play)) {
            withCurrent(currentGeneration, token) { current ->
                val currentState = current.playbackState
                val currentPlaying = currentState?.state == PlaybackState.STATE_PLAYING
                if (currentPlaying != playing || !mediaCanToggle(currentState?.actions ?: 0L, currentPlaying)) {
                    refresh()
                } else if (playing) {
                    current.transportControls.pause()
                } else {
                    current.transportControls.play()
                }
            }
        })
        addView(content)
        if (compact) return
        val query = mediaQuery(metadata)
        val extras = LinearLayout(context).apply { gravity = Gravity.END }
        if (options.enabled(FeedMediaPreferences.SEARCH) && query.isNotEmpty()) {
            val search = Intent(Intent.ACTION_SEARCH).setPackage(controller.packageName)
                .putExtra(SearchManager.QUERY, query).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (resolveSearch(search)) extras.addView(button(context.getString(R.string.feed_media_search)) {
                withCurrent(currentGeneration, token) { current ->
                    if (!options.enabled(FeedMediaPreferences.SEARCH)) { refresh(); return@withCurrent }
                    val currentQuery = mediaQuery(current.metadata)
                    if (currentQuery.isNotEmpty()) launch(Intent(Intent.ACTION_SEARCH).setPackage(current.packageName)
                        .putExtra(SearchManager.QUERY, currentQuery).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            })
        }
        if (options.enabled(FeedMediaPreferences.SHARE) && mediaShareText(metadata) != null) extras.addView(button(context.getString(R.string.feed_media_share)) {
            withCurrent(currentGeneration, token) { current ->
                if (!options.enabled(FeedMediaPreferences.SHARE)) { refresh(); return@withCurrent }
                mediaShareText(current.metadata)?.let { text ->
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                    launch(Intent.createChooser(send, context.getString(R.string.feed_media_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        })
        if (extras.childCount > 0) addView(extras)
        val controls = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        if (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L) controls.addView(button(context.getString(R.string.feed_media_previous)) {
            withTransport(currentGeneration, token, PlaybackState.ACTION_SKIP_TO_PREVIOUS) { skipToPrevious() }
        })
        val duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val position = state?.position ?: PlaybackState.PLAYBACK_POSITION_UNKNOWN
        if (actions and PlaybackState.ACTION_SEEK_TO != 0L && duration > 0 && position >= 0) {
            controls.addView(SeekBar(context).apply {
                max = 1000
                progress = mediaSeekProgress(position, duration)
                contentDescription = context.getString(R.string.feed_media_seek)
                progressTintList = ColorStateList.valueOf(foreground(true))
                thumbTintList = ColorStateList.valueOf(foreground(true))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onStartTrackingTouch(seekBar: SeekBar) {
                        withSeek(currentGeneration, token, duration) {
                            dragging = true
                            ticker?.let(handler::removeCallbacks)
                        }
                    }
                    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                        if (fromUser && !dragging) withSeek(currentGeneration, token, duration) {
                            it.transportControls.seekTo((duration.toDouble() * progress / 1000).toLong())
                        }
                    }
                    override fun onStopTrackingTouch(seekBar: SeekBar) {
                        if (!dragging || !isCurrent(currentGeneration, token)) return
                        dragging = false
                        withSeek(currentGeneration, token, duration) {
                            it.transportControls.seekTo((duration.toDouble() * seekBar.progress / 1000).toLong())
                        }
                        if (isCurrent(currentGeneration, token)) refresh()
                    }
                })
            }, LayoutParams(0, dp(48), 1f))
            seekBar = controls.getChildAt(controls.childCount - 1) as SeekBar
            updateProgress()
        }
        if (actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L) controls.addView(button(context.getString(R.string.feed_media_next)) {
            withTransport(currentGeneration, token, PlaybackState.ACTION_SKIP_TO_NEXT) { skipToNext() }
        })
        if (controls.childCount > 0) addView(controls)
    }

    private fun mediaQuery(metadata: MediaMetadata?): String =
        listOfNotNull(
            metadata?.getText(MediaMetadata.METADATA_KEY_TITLE)?.toString()?.takeIf { it.isNotBlank() },
            metadata?.getText(MediaMetadata.METADATA_KEY_ARTIST)?.toString()?.takeIf { it.isNotBlank() },
        ).joinToString(" ")

    private fun mediaShareText(metadata: MediaMetadata?): String? =
        metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_URI)?.takeIf {
            Uri.parse(it).scheme in listOf("http", "https")
        } ?: mediaQuery(metadata).takeIf { it.isNotEmpty() }

    private fun updateProgress() {
        val controller = selected ?: return
        val state = controller.playbackState ?: return
        val duration = controller.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: return
        val position = state.position
        if (position < 0) return
        val current = if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0) {
            (position + ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0) * state.playbackSpeed).toLong()).coerceAtLeast(0)
        } else position
        seekBar?.progress = mediaSeekProgress(current, duration)
    }

    private fun launch(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, R.string.feed_media_action_unavailable, Toast.LENGTH_SHORT).show()
        } catch (_: SecurityException) {
            Toast.makeText(context, R.string.feed_media_action_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun label(value: String, size: Float, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(foreground(false))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(value: String, action: () -> Unit) = object : TextView(context) {
        override fun getAccessibilityClassName(): CharSequence = android.widget.Button::class.java.name
    }.apply {
        text = value
        textSize = 14f
        setTextColor(foreground(true))
        gravity = Gravity.CENTER
        minHeight = dp(48)
        setPadding(dp(8), 0, dp(8), 0)
        isFocusable = true
        setBackgroundResource(android.R.drawable.list_selector_background)
        setOnClickListener { action() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
