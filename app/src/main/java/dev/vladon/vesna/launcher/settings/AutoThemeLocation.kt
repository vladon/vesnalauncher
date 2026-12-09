package dev.vladon.vesna.launcher.settings

internal data class AutoLocationFix(val latitude: Double, val longitude: Double, val elapsedMillis: Long)

internal enum class AutoLocationStatus { OFF, PERMISSION_REQUIRED, LOCATION_DISABLED, FINDING, UNAVAILABLE, AVAILABLE }

internal data class AutoLocationState(val status: AutoLocationStatus, val fix: AutoLocationFix? = null)

internal interface AutoLocationProvider {
    fun hasPermission(): Boolean
    fun isLocationEnabled(): Boolean
    fun lastKnown(): AutoLocationFix?
    fun watch(onChanged: () -> Unit)
    fun unwatch()
    fun request(onResult: (AutoLocationFix?) -> Unit): Boolean
    fun cancel()
}

internal class AutoLocationController(
    private val provider: AutoLocationProvider,
    private val elapsedMillis: () -> Long,
) {
    private val listeners = linkedSetOf<() -> Unit>()
    private var enabled = false
    private var watching = false
    private var requesting = false
    private var generation = 0
    private var lastAttempt: Long? = null
    private var lastLookup: Long? = null
    private var cached: AutoLocationFix? = null

    fun hasPermission(): Boolean = provider.hasPermission()

    fun snapshot(enabled: Boolean): AutoLocationState {
        if (!enabled) return AutoLocationState(AutoLocationStatus.OFF)
        if (!provider.hasPermission()) return AutoLocationState(AutoLocationStatus.PERMISSION_REQUIRED)
        if (!provider.isLocationEnabled()) return AutoLocationState(AutoLocationStatus.LOCATION_DISABLED)
        val now = elapsedMillis()
        val previous = cached?.takeIf { it.isRecent(now) }
        val lookup = lastLookup
        val known = if (lookup == null || now < lookup || (previous == null && now - lookup >= LOOKUP_INTERVAL_MILLIS)) {
            lastLookup = now
            provider.lastKnown()?.takeIf { it.isRecent(now) }
        } else null
        val fix = if (previous == null || (known != null && known.elapsedMillis > previous.elapsedMillis)) known else previous
        cached = fix
        return if (fix != null) AutoLocationState(AutoLocationStatus.AVAILABLE, fix)
        else AutoLocationState(if (requesting) AutoLocationStatus.FINDING else AutoLocationStatus.UNAVAILABLE)
    }

    fun start(listener: () -> Unit, enabled: Boolean) {
        if (listeners.add(listener) && listeners.size == 1) {
            lastAttempt = null
            lastLookup = null
        }
        update(enabled)
    }

    fun stop(listener: () -> Unit) {
        listeners.remove(listener)
        if (listeners.isEmpty()) stopWatching()
    }

    fun update(enabled: Boolean) {
        if (this.enabled != enabled) {
            this.enabled = enabled
            lastAttempt = null
            lastLookup = null
            if (!enabled) cached = null
        }
        if (!enabled || listeners.isEmpty()) {
            stopWatching()
            return
        }
        if (!watching) {
            watching = true
            provider.watch {
                lastAttempt = null
                lastLookup = null
                update(this.enabled)
                notifyListeners()
            }
        }
        val state = snapshot(true)
        if (state.status == AutoLocationStatus.PERMISSION_REQUIRED || state.status == AutoLocationStatus.LOCATION_DISABLED) {
            cached = null
            cancelRequest()
            lastAttempt = null
            lastLookup = null
            return
        }
        if (state.status == AutoLocationStatus.AVAILABLE) {
            if (requesting) cancelRequest()
            return
        }
        if (state.status != AutoLocationStatus.UNAVAILABLE || requesting) return
        val now = elapsedMillis()
        if (lastAttempt?.let { now >= it && now - it < RETRY_MILLIS } == true) return
        lastAttempt = now
        val requestGeneration = ++generation
        requesting = true
        if (!provider.request { fix ->
                if (requestGeneration == generation && requesting) {
                    requesting = false
                    provider.cancel()
                    val recent = fix?.takeIf { it.isRecent(elapsedMillis()) }
                    if (recent != null && (cached == null || recent.elapsedMillis > cached!!.elapsedMillis)) cached = recent
                    notifyListeners()
                }
            }) {
            requesting = false
        }
    }

    private fun stopWatching() {
        cancelRequest()
        if (watching) {
            watching = false
            provider.unwatch()
        }
    }

    private fun cancelRequest() {
        generation++
        if (requesting) {
            requesting = false
            provider.cancel()
        }
    }

    private fun notifyListeners() = listeners.toList().forEach { it() }

    private fun AutoLocationFix.isRecent(now: Long): Boolean =
        latitude.isFinite() && latitude in -90.0..90.0 && longitude.isFinite() && longitude in -180.0..180.0 &&
            elapsedMillis > 0 && now >= elapsedMillis && now - elapsedMillis < MAX_AGE_MILLIS

    companion object {
        const val MAX_AGE_MILLIS = 60 * 60 * 1000L
        private const val RETRY_MILLIS = 15 * 60 * 1000L
        private const val LOOKUP_INTERVAL_MILLIS = 60 * 1000L
    }
}
