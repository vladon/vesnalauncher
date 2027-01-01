package dev.vladon.vesna.launcher.notifications

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Process
import android.os.UserManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.settings.MIN_STYLE_ACCENT_CONTRAST
import dev.vladon.vesna.launcher.settings.MAX_STYLE_ACCENT_CONTRAST
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.MAX_STYLE_TEXT_CONTRAST
import dev.vladon.vesna.launcher.settings.MIN_STYLE_TEXT_TONE_DIFFERENCE
import dev.vladon.vesna.launcher.settings.MAX_STYLE_TEXT_TONE_DIFFERENCE
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class BadgeStyle { DYNAMIC, DOTS, NUMERIC }
enum class BadgeSize { LARGE, MEDIUM, SMALL }
enum class BadgePosition { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

data class BadgePopup(val title: String, val text: String, val contentIntent: PendingIntent? = null)
data class BadgeData(
    val count: Int,
    val image: Icon? = null,
    val popups: List<BadgePopup> = emptyList(),
    val color: Int? = null,
)

/** Retains only the current, eligible profile and rejects snapshots begun before invalidation. */
internal class BadgeCache(private val eligibleSerial: () -> Long?, private val onChange: () -> Unit) {
    private val state = mutableMapOf<Pair<String, Long>, BadgeData>()
    @get:Synchronized
    var generation: Long = 0L
        private set

    private fun changed() {
        generation++
        onChange()
    }

    @Synchronized
    fun invalidate() {
        val serial = eligibleSerial()
        state.keys.removeAll { it.second != serial }
        changed()
    }

    @Synchronized
    fun replace(entries: Map<Pair<String, Long>, BadgeData>, expectedGeneration: Long = generation) {
        if (expectedGeneration != generation) return
        val serial = eligibleSerial()
        state.clear()
        if (serial != null) {
            entries.forEach { (key, value) -> if (key.second == serial) state[key] = value }
        }
        changed()
    }

    @Synchronized
    fun redact(images: Boolean = false, popups: Boolean = false, counts: Boolean = false, colors: Boolean = false) {
        for (entry in state.entries) {
            val data = entry.value
            entry.setValue(data.copy(
                count = if (counts) 1 else data.count,
                image = if (images) null else data.image,
                popups = if (popups) emptyList() else data.popups,
                color = if (colors) null else data.color,
            ))
        }
        invalidate()
    }

    @Synchronized
    fun get(key: Pair<String, Long>): BadgeData? {
        val data = state[key] ?: return null
        if (key.second != eligibleSerial()) {
            clear()
            return null
        }
        return data
    }

    @Synchronized
    fun clear() {
        state.clear()
        changed()
    }
}

object NotificationBadges {
    private lateinit var prefs: SharedPreferences
    private lateinit var users: UserManager
    private var receiverRegistered = false
    private val _updates = MutableStateFlow(0L)
    val updates: StateFlow<Long> = _updates
    private val cache = BadgeCache(::eligibleCurrentSerial) {
        dismissBadgeNotificationPopups()
        _updates.update { it + 1 }
    }

    internal var refresh: (() -> Unit)? = null
    internal val generation: Long get() = cache.generation

    private val profileReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = profileChanged()
    }

    private fun refreshIfEligible() {
        if (enabled && eligibleCurrentSerial() != null) refresh?.invoke()
    }

    var enabled: Boolean
        get() = prefs.getBoolean("notification_dots_enabled", false)
        set(value) {
            prefs.edit { putBoolean("notification_dots_enabled", value) }
            if (value) cache.invalidate() else cache.clear()
            refreshIfEligible()
        }
    var style: BadgeStyle
        get() = enumValues<BadgeStyle>().firstOrNull { it.name == prefs.getString("badge_style", null) } ?: BadgeStyle.DYNAMIC
        set(value) {
            prefs.edit { putString("badge_style", value.name) }
            cache.redact(images = value != BadgeStyle.DYNAMIC, counts = value != BadgeStyle.NUMERIC, colors = value != BadgeStyle.DYNAMIC)
            refreshIfEligible()
        }
    var size: BadgeSize
        get() = enumValues<BadgeSize>().firstOrNull { it.name == prefs.getString("badge_size", null) } ?: BadgeSize.SMALL
        set(value) {
            prefs.edit { putString("badge_size", value.name) }
            cache.invalidate()
        }
    var position: BadgePosition
        get() = enumValues<BadgePosition>().firstOrNull { it.name == prefs.getString("badge_position", null) } ?: BadgePosition.TOP_RIGHT
        set(value) {
            prefs.edit { putString("badge_position", value.name) }
            cache.invalidate()
        }
    var numericCornerRadius: Int
        get() = prefs.getInt("badge_numeric_corner_radius", 100).coerceIn(0, 100)
        set(value) {
            val effectiveValue = value.coerceIn(0, 100)
            if (effectiveValue == numericCornerRadius) return
            prefs.edit { putInt("badge_numeric_corner_radius", effectiveValue) }
            _updates.update { it + 1 }
        }
    var numericOutline: Boolean
        get() = prefs.getBoolean("badge_numeric_outline", false)
        set(value) {
            if (value == numericOutline) return
            prefs.edit { putBoolean("badge_numeric_outline", value) }
            _updates.update { it + 1 }
        }
    private fun getNumericColor(key: String): Int? =
        if (prefs.contains(key)) prefs.getInt(key, 0) or 0xFF000000.toInt() else null

    private fun setNumericColor(key: String, value: Int?) {
        val opaqueValue = value?.or(0xFF000000.toInt())
        if (opaqueValue == getNumericColor(key)) return
        prefs.edit {
            if (opaqueValue == null) remove(key) else putInt(key, opaqueValue)
        }
        _updates.update { it + 1 }
    }

    var numericSurfaceColor: Int?
        get() = getNumericColor("badge_numeric_surface_color")
        set(value) = setNumericColor("badge_numeric_surface_color", value)
    var numericTextColor: Int?
        get() = getNumericColor("badge_numeric_text_color")
        set(value) = setNumericColor("badge_numeric_text_color", value)
    var numericAccentColor: Int?
        get() = getNumericColor("badge_numeric_accent_color")
        set(value) = setNumericColor("badge_numeric_accent_color", value)
    var numericMinimumTextContrast: Int
        get() = prefs.getInt("badge_numeric_minimum_text_contrast", MIN_STYLE_TEXT_CONTRAST)
            .coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST)
        set(value) {
            val effectiveValue = value.coerceIn(MIN_STYLE_TEXT_CONTRAST, MAX_STYLE_TEXT_CONTRAST)
            if (effectiveValue == numericMinimumTextContrast) return
            prefs.edit { putInt("badge_numeric_minimum_text_contrast", effectiveValue) }
            _updates.update { it + 1 }
        }
    var numericMinimumTextToneDifference: Int
        get() = prefs.getInt("badge_numeric_minimum_text_tone_difference", MIN_STYLE_TEXT_TONE_DIFFERENCE)
            .coerceIn(MIN_STYLE_TEXT_TONE_DIFFERENCE, MAX_STYLE_TEXT_TONE_DIFFERENCE)
        set(value) {
            val effectiveValue = value.coerceIn(MIN_STYLE_TEXT_TONE_DIFFERENCE, MAX_STYLE_TEXT_TONE_DIFFERENCE)
            if (effectiveValue == numericMinimumTextToneDifference) return
            prefs.edit { putInt("badge_numeric_minimum_text_tone_difference", effectiveValue) }
            _updates.update { it + 1 }
        }
    var numericMinimumAccentContrast: Int
        get() = prefs.getInt("badge_numeric_minimum_accent_contrast", MIN_STYLE_ACCENT_CONTRAST)
            .coerceIn(MIN_STYLE_ACCENT_CONTRAST, MAX_STYLE_ACCENT_CONTRAST)
        set(value) {
            val effectiveValue = value.coerceIn(MIN_STYLE_ACCENT_CONTRAST, MAX_STYLE_ACCENT_CONTRAST)
            if (effectiveValue == numericMinimumAccentContrast) return
            prefs.edit { putInt("badge_numeric_minimum_accent_contrast", effectiveValue) }
            _updates.update { it + 1 }
        }
    var dynamicImages: Boolean
        get() = prefs.getBoolean("badge_dynamic_images", false)
        set(value) {
            prefs.edit { putBoolean("badge_dynamic_images", value) }
            if (value) cache.invalidate() else cache.redact(images = true)
            refreshIfEligible()
        }
    internal val popupContentExplicit: Boolean
        get() = prefs.contains("badge_popup_content")
    internal val popupContentAllowed: Boolean
        get() = popupContentExplicit && popupContent
    var popupContent: Boolean
        get() = prefs.getBoolean("badge_popup_content", true)
        set(value) {
            if (value == popupContent && popupContentExplicit) return
            prefs.edit { putBoolean("badge_popup_content", value) }
            if (value) cache.invalidate() else cache.redact(popups = true)
            refreshIfEligible()
            _updates.update { it + 1 }
        }

    fun init(context: Context) {
        val app = context.applicationContext
        prefs = app.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        users = app.getSystemService(UserManager::class.java)
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
                addAction(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
                addAction(Intent.ACTION_MANAGED_PROFILE_ADDED)
                addAction(Intent.ACTION_MANAGED_PROFILE_REMOVED)
                addAction(Intent.ACTION_MANAGED_PROFILE_UNLOCKED)
                addAction(Intent.ACTION_USER_UNLOCKED)
                if (Build.VERSION.SDK_INT >= 31) {
                    addAction(Intent.ACTION_PROFILE_ACCESSIBLE)
                    addAction(Intent.ACTION_PROFILE_INACCESSIBLE)
                }
            }
            ContextCompat.registerReceiver(app, profileReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            receiverRegistered = true
        }
    }

    internal fun eligibleCurrentSerial(): Long? = try {
        val user = Process.myUserHandle()
        if (!users.isUserUnlocked(user) || users.isQuietModeEnabled(user)) null
        else users.getSerialNumberForUser(user).takeIf { it >= 0L }
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    internal fun profileChanged() {
        cache.invalidate()
        refreshIfEligible()
    }

    internal fun replace(entries: Map<Pair<String, Long>, BadgeData>, expectedGeneration: Long = generation) =
        cache.replace(if (enabled) entries else emptyMap(), expectedGeneration)

    fun badge(key: AppKey): BadgeData? =
        if (enabled) cache.get(key.packageName to key.userSerial) else null

    fun popupNotifications(key: AppKey): List<BadgePopup> =
        if (enabled && popupContentAllowed) badge(key)?.popups.orEmpty() else emptyList()

    fun clear() = cache.clear()
}
