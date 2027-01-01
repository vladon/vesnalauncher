package dev.vladon.vesna.launcher.notifications

import android.app.Notification
import android.graphics.Color
import android.os.Process
import android.os.UserHandle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

internal class NotificationListenerConnections {
    private val observers = mutableSetOf<(Boolean) -> Unit>()
    private var connected = false

    fun add(observer: (Boolean) -> Unit) {
        observers.add(observer)
    }

    fun remove(observer: (Boolean) -> Unit) {
        observers.remove(observer)
    }

    fun update(value: Boolean) {
        if (connected == value) return
        connected = value
        observers.toList().forEach { it(value) }
    }
}

class VesnaNotificationListener : NotificationListenerService() {
    private var connected = false

    companion object {
        private val connectionObservers = NotificationListenerConnections()

        internal fun addConnectionObserver(observer: (Boolean) -> Unit) {
            connectionObservers.add(observer)
        }

        internal fun removeConnectionObserver(observer: (Boolean) -> Unit) {
            connectionObservers.remove(observer)
        }

        private fun connectionChanged(connected: Boolean) {
            connectionObservers.update(connected)
        }
    }

    override fun onListenerConnected() {
        connected = true
        NotificationBadges.refresh = ::rebuild
        rebuild()
        connectionChanged(true)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = rebuild()
    override fun onNotificationRemoved(sbn: StatusBarNotification) = rebuild()
    override fun onNotificationRankingUpdate(rankingMap: RankingMap) = rebuild()

    override fun onListenerDisconnected() {
        disconnect()
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }

    private fun disconnect() {
        if (!connected) return
        connected = false
        NotificationBadges.refresh = null
        NotificationBadges.clear()
        connectionChanged(false)
    }

    private fun rebuild() {
        if (!connected) return
        val generation = NotificationBadges.generation
        val serial = NotificationBadges.eligibleCurrentSerial()
        if (!NotificationBadges.enabled || serial == null) {
            NotificationBadges.replace(emptyMap(), generation)
            return
        }
        val rankings = currentRanking
        val ranking = Ranking()
        NotificationBadges.replace(buildBadgeData(
            activeNotifications.orEmpty(),
            Process.myUserHandle(),
            { serial },
            { key -> !rankings.getRanking(key, ranking) || ranking.canShowBadge() },
            NotificationBadges.enabled,
            NotificationBadges.style,
            NotificationBadges.dynamicImages,
            NotificationBadges.popupContentAllowed,
            packageName,
        ), generation)
    }
}

internal fun buildBadgeData(
    notifications: Array<out StatusBarNotification>,
    currentUser: UserHandle,
    serialForUser: (UserHandle) -> Long,
    canShowBadge: (String) -> Boolean,
    enabled: Boolean,
    style: BadgeStyle,
    dynamicImages: Boolean,
    popupContent: Boolean,
    ownPackageName: String,
): Map<Pair<String, Long>, BadgeData> {
    if (!enabled) return emptyMap()
    val entries = mutableMapOf<Pair<String, Long>, BadgeData>()
    for (sbn in notifications) {
        // Public APIs cannot establish another profile's separate-challenge state.
        if (sbn.user != currentUser) continue
        if (sbn.packageName == ownPackageName) continue
        val serial = serialForUser(sbn.user)
        if (serial < 0) continue
        val notification = sbn.notification
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 || !canShowBadge(sbn.key)) continue
        val key = sbn.packageName to serial
        val previous = entries[key]
        val image = if (style == BadgeStyle.DYNAMIC && dynamicImages) notification.getLargeIcon() else null
        val popup = if (popupContent) {
            val extras = notification.extras
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.take(200).orEmpty()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.take(500).orEmpty()
            if (title.isNotBlank() || text.isNotBlank()) BadgePopup(title, text, notification.contentIntent) else null
        } else null
        entries[key] = BadgeData(
            count = if (style == BadgeStyle.NUMERIC) {
                ((previous?.count ?: 0).toLong() + notification.number.coerceAtLeast(1))
                    .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            } else 1,
            image = image ?: previous?.image,
            color = if (style == BadgeStyle.DYNAMIC) {
                if (notification.color != Notification.COLOR_DEFAULT) notification.color or Color.BLACK else previous?.color
            } else null,
            popups = if (popup != null) (previous?.popups.orEmpty() + popup).take(5) else previous?.popups.orEmpty(),
        )
    }
    return entries
}
