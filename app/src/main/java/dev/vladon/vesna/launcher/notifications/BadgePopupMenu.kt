package dev.vladon.vesna.launcher.notifications

import android.app.PendingIntent
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.ui.VesnaPopupMenu
import java.util.Collections
import java.util.WeakHashMap

internal interface BadgePopupSource {
    val generation: Long
    fun notifications(key: AppKey): List<BadgePopup>
}

internal class BadgePopupScope(private val source: BadgePopupSource) {
    private val menus = Collections.newSetFromMap(WeakHashMap<VesnaPopupMenu, Boolean>())

    fun dismiss() {
        if (menus.isEmpty()) return
        val open = menus.toList()
        menus.clear()
        open.forEach { it.dismiss() }
    }

    private fun currentNotification(key: AppKey, index: Int, generation: Long): BadgePopup? {
        if (generation != source.generation) return null
        val notification = source.notifications(key).getOrNull(index) ?: return null
        return notification.takeIf { generation == source.generation }
    }

    fun activate(key: AppKey, index: Int, generation: Long, onOpen: () -> Unit) {
        val notification = currentNotification(key, index, generation) ?: return
        val intent = notification.contentIntent
        if (intent == null) {
            onOpen()
        } else try {
            intent.send()
        } catch (_: PendingIntent.CanceledException) {
            if (currentNotification(key, index, generation) != null) onOpen()
        }
    }

    fun addNotifications(menu: VesnaPopupMenu, key: AppKey, onOpen: () -> Unit) {
        val generation = source.generation
        val notifications = source.notifications(key)
        if (notifications.isEmpty() || generation != source.generation) return
        menus.add(menu)
        for ((index, notification) in notifications.withIndex()) {
            val label = listOf(notification.title, notification.text).filter { it.isNotBlank() }.joinToString("\n")
            menu.add(label) { activate(key, index, generation, onOpen) }
            menu.containsNotificationContent = true
        }
    }
}

private val badgePopupScope = BadgePopupScope(object : BadgePopupSource {
    override val generation: Long get() = NotificationBadges.generation
    override fun notifications(key: AppKey): List<BadgePopup> = NotificationBadges.popupNotifications(key)
})

internal fun dismissBadgeNotificationPopups() = badgePopupScope.dismiss()

/** Adds only the notification content explicitly enabled for this app's profile. */
internal fun VesnaPopupMenu.addBadgeNotifications(key: AppKey, onOpen: () -> Unit) =
    badgePopupScope.addNotifications(this, key, onOpen)
