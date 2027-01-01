package dev.vladon.vesna.launcher.notifications

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Icon
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.service.notification.StatusBarNotification
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.ui.AppIconView
import dev.vladon.vesna.launcher.workspace.FolderPin
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class NotificationListenerBadgeTest {
    private lateinit var context: Context
    private var previousRefresh: (() -> Unit)? = null
    private var previousEnabled = false
    private lateinit var previousStyle: BadgeStyle
    private lateinit var previousSize: BadgeSize
    private lateinit var previousPosition: BadgePosition
    private var previousImages = false
    private var previousPopup = false
    private var previousPopupExplicit = false

    @Before
    fun setUp() = onMain {
        context = ApplicationProvider.getApplicationContext()
        NotificationBadges.init(context)
        previousRefresh = NotificationBadges.refresh
        NotificationBadges.refresh = null
        previousEnabled = NotificationBadges.enabled
        previousStyle = NotificationBadges.style
        previousSize = NotificationBadges.size
        previousPosition = NotificationBadges.position
        previousImages = NotificationBadges.dynamicImages
        previousPopup = NotificationBadges.popupContent
        previousPopupExplicit = NotificationBadges.popupContentExplicit
        NotificationBadges.clear()
        NotificationBadges.enabled = true
        NotificationBadges.style = BadgeStyle.DYNAMIC
        NotificationBadges.size = BadgeSize.SMALL
        NotificationBadges.position = BadgePosition.TOP_RIGHT
        NotificationBadges.dynamicImages = false
        NotificationBadges.popupContent = false
    }

    @After
    fun tearDown() = onMain {
        NotificationBadges.clear()
        NotificationBadges.style = previousStyle
        NotificationBadges.size = previousSize
        NotificationBadges.position = previousPosition
        NotificationBadges.dynamicImages = previousImages
        if (previousPopupExplicit) {
            NotificationBadges.popupContent = previousPopup
        } else {
            context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
                .edit().remove("badge_popup_content").apply()
        }
        NotificationBadges.enabled = previousEnabled
        NotificationBadges.refresh = previousRefresh
        previousRefresh?.invoke()
    }

    @Test
    fun settingsPersistAndPopupContentRequiresTheCorrectUnlockedProfile() = onMain {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val own = AppKey("qa.chatty", "Main", serial)
        val other = own.copy(userSerial = serial + 100_000_000L)
        val message = BadgePopup("Private title", "Private text")
        NotificationBadges.replace(mapOf(
            (own.packageName to serial) to BadgeData(3, popups = listOf(message)),
            (other.packageName to other.userSerial) to BadgeData(8, popups = listOf(BadgePopup("Work", "Secret"))),
        ))
        assertEquals(3, NotificationBadges.badge(own)?.count)
        assertNull(NotificationBadges.badge(other))
        assertTrue(NotificationBadges.popupNotifications(own).isEmpty())
        NotificationBadges.popupContent = true
        assertEquals(listOf(message), NotificationBadges.popupNotifications(own))
        assertTrue(NotificationBadges.popupNotifications(other).isEmpty())
        NotificationBadges.style = BadgeStyle.NUMERIC
        NotificationBadges.size = BadgeSize.LARGE
        NotificationBadges.position = BadgePosition.BOTTOM_LEFT
        NotificationBadges.init(context)
        assertEquals(BadgeStyle.NUMERIC, NotificationBadges.style)
        assertEquals(BadgeSize.LARGE, NotificationBadges.size)
        assertEquals(BadgePosition.BOTTOM_LEFT, NotificationBadges.position)
        NotificationBadges.enabled = false
        assertNull(NotificationBadges.badge(own))
        assertTrue(NotificationBadges.popupNotifications(own).isEmpty())
    }

    @Test
    fun enablingBadgesDoesNotOptIntoExtraContent() = onMain {
        val preferences = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf(
            "notification_dots_enabled", "badge_style", "badge_size", "badge_position",
            "badge_dynamic_images", "badge_popup_content",
        )
        val previous = keys.associateWith { preferences.all[it] }
        try {
            preferences.edit().apply { keys.forEach { remove(it) } }.commit()
            NotificationBadges.init(context)
            assertFalse(NotificationBadges.enabled)
            assertEquals(BadgeStyle.DYNAMIC, NotificationBadges.style)
            assertEquals(BadgeSize.SMALL, NotificationBadges.size)
            assertEquals(BadgePosition.TOP_RIGHT, NotificationBadges.position)
            assertFalse(NotificationBadges.dynamicImages)
            assertTrue(NotificationBadges.popupContent)
            assertFalse(NotificationBadges.popupContentExplicit)
            assertFalse(NotificationBadges.popupContentAllowed)
            NotificationBadges.enabled = true
            assertEquals(BadgeStyle.DYNAMIC, NotificationBadges.style)
            assertTrue(NotificationBadges.popupContent)
            assertFalse(NotificationBadges.popupContentExplicit)
            assertFalse(NotificationBadges.popupContentAllowed)
            assertFalse(NotificationBadges.dynamicImages)
            NotificationBadges.popupContent = true
            assertTrue(NotificationBadges.popupContent)
            assertTrue(NotificationBadges.popupContentExplicit)
            assertTrue(NotificationBadges.popupContentAllowed)
            NotificationBadges.popupContent = false
            assertFalse(NotificationBadges.popupContent)
            assertFalse(NotificationBadges.popupContentAllowed)
        } finally {
            preferences.edit().apply {
                previous.forEach { (key, value) ->
                    when (value) {
                        null -> remove(key)
                        is String -> putString(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is Long -> putLong(key, value)
                        is Float -> putFloat(key, value)
                        is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                    }
                }
            }.commit()
            NotificationBadges.init(context)
        }
    }

    @Test
    fun selectingDotsImmediatelyRedactsCachedBadge() = onMain {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val key = AppKey("qa.chatty", "Main", serial)
        NotificationBadges.refresh = null
        NotificationBadges.style = BadgeStyle.NUMERIC
        val data = BadgeData(7, Icon.createWithResource(context, android.R.drawable.ic_dialog_info), color = Color.CYAN)
        NotificationBadges.replace(mapOf((key.packageName to serial) to data))
        assertEquals(data, NotificationBadges.badge(key))
        NotificationBadges.style = BadgeStyle.DOTS
        assertEquals(BadgeData(1), NotificationBadges.badge(key))
    }

    @Test
    fun replaceAndClearUpdateCurrentProfileBadges() = onMain {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val first = AppKey("qa.first", "Main", serial)
        val second = AppKey("qa.second", "Main", serial)
        NotificationBadges.replace(mapOf(
            (first.packageName to serial) to BadgeData(2),
            (second.packageName to serial) to BadgeData(3),
        ))
        assertEquals(2, NotificationBadges.badge(first)?.count)
        assertEquals(3, NotificationBadges.badge(second)?.count)
        NotificationBadges.replace(mapOf((second.packageName to serial) to BadgeData(3)))
        assertNull(NotificationBadges.badge(first))
        assertEquals(3, NotificationBadges.badge(second)?.count)
        NotificationBadges.clear()
        assertNull(NotificationBadges.badge(second))
    }

    @Test
    fun disablingClearsAndMutesBadgesUntilFreshRebuild() = onMain {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val key = AppKey("qa.chatty", "Main", serial)
        val entries = mapOf((key.packageName to serial) to BadgeData(3))
        NotificationBadges.replace(entries)
        assertEquals(3, NotificationBadges.badge(key)?.count)
        NotificationBadges.enabled = false
        assertNull(NotificationBadges.badge(key))
        NotificationBadges.replace(entries)
        assertNull(NotificationBadges.badge(key))
        NotificationBadges.enabled = true
        assertNull(NotificationBadges.badge(key))
        NotificationBadges.replace(entries)
        assertEquals(3, NotificationBadges.badge(key)?.count)
    }

    @Test
    fun appTileUsesProfileCountAndClearsBadgeWhenRecycled() = onMain {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val key = AppKey("qa.chatty", "Main", serial)
        NotificationBadges.style = BadgeStyle.NUMERIC
        NotificationBadges.replace(mapOf((key.packageName to serial) to BadgeData(3)))
        val tile = AppIconView(context)
        tile.bind(LauncherApp(key, "Chat", ColorDrawable(Color.BLUE)))
        assertTrue(tile.notificationDotShowing)
        val info = AccessibilityNodeInfo.obtain()
        try {
            tile.onInitializeAccessibilityNodeInfo(info)
            assertEquals("Chat, " + context.resources.getQuantityString(R.plurals.accessibility_notification_count, 3, 3),
                info.contentDescription.toString())
        } finally {
            info.recycle()
        }
        tile.bindContent(null, "Folder", "Folder")
        assertFalse(tile.notificationDotShowing)
    }

    @Test
    fun folderCountsEachAppAndProfileOnlyOnce() = onMain {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val first = LauncherApp(AppKey("qa.first", "Main", serial), "First")
        val second = LauncherApp(AppKey("qa.second", "Main", serial), "Second")
        NotificationBadges.style = BadgeStyle.NUMERIC
        NotificationBadges.replace(mapOf(
            ("qa.first" to serial) to BadgeData(2),
            ("qa.second" to serial) to BadgeData(3),
        ))
        val tile = AppIconView(context)
        tile.bindContent(null, "Folder", "Folder")
        tile.refreshFolderNotificationBadge(listOf(
            FolderPin(1L, first), FolderPin(2L, first.copy(key = first.key.copy(className = "Other"))),
            FolderPin(3L, second),
        ))
        val info = AccessibilityNodeInfo.obtain()
        try {
            tile.onInitializeAccessibilityNodeInfo(info)
            assertEquals("Folder, " + context.resources.getQuantityString(R.plurals.accessibility_notification_count, 5, 5),
                info.contentDescription.toString())
        } finally {
            info.recycle()
        }
        NotificationBadges.clear()
        tile.refreshFolderNotificationBadge(listOf(FolderPin(1L, first)))
        assertFalse(tile.notificationDotShowing)
    }

    @Test
    fun dynamicFolderBadgeShowsNotifiedAppsWithoutNotificationImages() = onMain {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val first = LauncherApp(AppKey("qa.first", "Main", serial), "First", ColorDrawable(Color.BLUE))
        val second = LauncherApp(AppKey("qa.second", "Main", serial), "Second", ColorDrawable(Color.GREEN))
        NotificationBadges.style = BadgeStyle.DYNAMIC
        NotificationBadges.size = BadgeSize.LARGE
        NotificationBadges.dynamicImages = false
        NotificationBadges.replace(mapOf(("qa.first" to serial) to BadgeData(1), ("qa.second" to serial) to BadgeData(1)))
        val tile = AppIconView(context)
        tile.bindContent(null, "Folder", "Folder")
        tile.refreshFolderNotificationBadge(listOf(FolderPin(1L, first), FolderPin(2L, second)))
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        try {
            tile.findViewById<ImageView>(R.id.app_icon).foreground.apply {
                setBounds(0, 0, 100, 100)
                draw(Canvas(bitmap))
            }
            assertTrue((0 until 46).any { y -> (54 until 100).any { x -> bitmap.getPixel(x, y) == Color.BLUE } })
            assertTrue((0 until 46).any { y -> (54 until 100).any { x -> bitmap.getPixel(x, y) == Color.GREEN } })
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun badgeDrawableReflectsSizePositionCountAndDynamicImage() = onMain {
        fun render(style: BadgeStyle, size: BadgeSize, position: BadgePosition, image: ColorDrawable? = null): Bitmap {
            val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
            NotificationBadgeDrawable(Color.RED, 8, style, size, position, image).apply {
                setBounds(0, 0, 100, 100)
                draw(Canvas(bitmap))
            }
            return bitmap
        }
        val small = render(BadgeStyle.DOTS, BadgeSize.SMALL, BadgePosition.TOP_RIGHT)
        val large = render(BadgeStyle.DOTS, BadgeSize.LARGE, BadgePosition.TOP_RIGHT)
        val bottom = render(BadgeStyle.DOTS, BadgeSize.SMALL, BadgePosition.BOTTOM_LEFT)
        val number = render(BadgeStyle.NUMERIC, BadgeSize.LARGE, BadgePosition.TOP_RIGHT)
        val image = render(BadgeStyle.DYNAMIC, BadgeSize.SMALL, BadgePosition.TOP_RIGHT, ColorDrawable(Color.GREEN))
        try {
            assertEquals(Color.TRANSPARENT, small.getPixel(72, 16))
            assertEquals(Color.RED, large.getPixel(72, 16))
            assertEquals(Color.RED, bottom.getPixel(10, 90))
            assertEquals(Color.TRANSPARENT, bottom.getPixel(90, 10))
            assertTrue((0 until 46).any { y -> (54 until 100).any { x -> number.getPixel(x, y) == Color.BLACK } })
            assertEquals(Color.GREEN, image.getPixel(84, 16))
            val pale = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
            try {
                NotificationBadgeDrawable(0xffffb4ab.toInt(), 8, BadgeStyle.NUMERIC, BadgeSize.LARGE, BadgePosition.TOP_RIGHT).apply {
                    setBounds(0, 0, 100, 100)
                    draw(Canvas(pale))
                }
                assertTrue((0 until 46).any { y -> (54 until 100).any { x -> pale.getPixel(x, y) == Color.BLACK } })
            } finally {
                pale.recycle()
            }
        } finally {
            listOf(small, large, bottom, number, image).forEach(Bitmap::recycle)
        }
    }

    private fun onMain(block: () -> Unit) {
        val task = FutureTask { block() }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
        task.get()
    }
}

@RunWith(AndroidJUnit4::class)
class NotificationListenerConnectionsTest {
    @Test
    fun disconnectNotifiesOnlyRegisteredObservers() {
        val connections = NotificationListenerConnections()
        val active = mutableListOf<Boolean>()
        val removed = mutableListOf<Boolean>()
        val activeObserver: (Boolean) -> Unit = { active.add(it) }
        val removedObserver: (Boolean) -> Unit = { removed.add(it) }
        connections.add(activeObserver)
        connections.add(removedObserver)
        connections.update(true)
        connections.remove(removedObserver)
        connections.update(false)
        connections.update(false)
        connections.remove(activeObserver)
        connections.update(true)
        connections.update(false)
        assertEquals(listOf(true, false), active)
        assertEquals(listOf(true), removed)
    }
}

@RunWith(AndroidJUnit4::class)
class BadgeCachePrivacyTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun groupsAndRankingDoNotInflateCountsOrMixProfiles() {
        val personal = UserHandle.getUserHandleForUid(10_000)
        val work = UserHandle.getUserHandleForUid(1_010_000)
        val first = notification(1, personal, 4, "Personal")
        val second = notification(2, personal, 0, "Another")
        val summary = notification(3, personal, 20, "Summary").apply {
            notification.flags = notification.flags or Notification.FLAG_GROUP_SUMMARY
        }
        val hidden = notification(4, personal, 9, "Hidden")
        val workItem = notification(5, work, 2, "Work")
        val ownItem = notification(6, personal, 1, "Own", context.packageName)
        val serialQueries = mutableListOf<UserHandle>()
        val data = buildBadgeData(
            arrayOf(first, second, summary, hidden, workItem, ownItem),
            personal,
            { user -> serialQueries.add(user); if (user == personal) 0L else 10L },
            { it != hidden.key },
            true, BadgeStyle.NUMERIC, true, true, context.packageName,
        )
        assertEquals(5, data.getValue("qa.chatty" to 0L).count)
        assertEquals(listOf("Personal", "Another"), data.getValue("qa.chatty" to 0L).popups.map { it.title })
        assertNull(data["qa.chatty" to 10L])
        assertNull(data[context.packageName to 0L])
        assertFalse(serialQueries.contains(work))
        assertNull(data.getValue("qa.chatty" to 0L).image)
        assertNull(data.getValue("qa.chatty" to 0L).color)

        val dynamic = buildBadgeData(arrayOf(first), personal, { 0L }, { true }, true, BadgeStyle.DYNAMIC, true, false, context.packageName)
        assertNotNull(dynamic.getValue("qa.chatty" to 0L).image)
        assertEquals(Color.CYAN, dynamic.getValue("qa.chatty" to 0L).color)

        val dots = buildBadgeData(arrayOf(first, second), personal, { 0L }, { true }, true, BadgeStyle.DOTS, false, false, context.packageName)
        assertEquals(BadgeData(1), dots.getValue("qa.chatty" to 0L))

        val privateData = buildBadgeData(arrayOf(first), personal, { 0L }, { true }, true, BadgeStyle.DYNAMIC, false, false, context.packageName)
        assertNull(privateData.getValue("qa.chatty" to 0L).image)
        assertTrue(privateData.getValue("qa.chatty" to 0L).popups.isEmpty())
        assertTrue(buildBadgeData(arrayOf(first), personal, { 0L }, { true }, false, BadgeStyle.DYNAMIC, true, true, context.packageName).isEmpty())
    }

    @Test
    fun profileEligibilityRejectsWorkAndLateSnapshotsWithoutLosingPersonalContent() {
        var eligible: Long? = 7L
        var changes = 0
        val cache = BadgeCache({ eligible }) { changes++ }
        val personal = "qa.chatty" to 7L
        val work = "qa.chatty" to 10L
        val pending = PendingIntent.getBroadcast(
            context, 613, Intent("dev.vladon.vesna.synthetic.BADGE.${UUID.randomUUID()}").setPackage(context.packageName),
            PendingIntent.FLAG_IMMUTABLE,
        )
        try {
            val workData = BadgeData(8, Icon.createWithResource(context, android.R.drawable.ic_dialog_info),
                listOf(BadgePopup("Work private", "Work text", pending)))
            val personalData = BadgeData(3, Icon.createWithResource(context, android.R.drawable.ic_dialog_info),
                listOf(BadgePopup("Personal", "Content", pending)))
            val entries = mapOf(personal to personalData, work to workData)
            cache.replace(entries)
            assertEquals(personalData, cache.get(personal))
            assertNull(cache.get(work))
            // Even an unlocked profile with an unknown work challenge was never retained.
            eligible = 10L
            assertNull(cache.get(work))
            eligible = 7L
            val stale = cache.generation
            // A work profile is paused or unavailable while personal remains eligible.
            cache.invalidate()
            assertEquals(personalData, cache.get(personal))
            cache.replace(mapOf(personal to BadgeData(99), work to workData), stale)
            assertEquals(personalData, cache.get(personal))

            eligible = null
            cache.invalidate()
            assertNull(cache.get(personal))
            eligible = 7L
            cache.invalidate()
            assertNull(cache.get(personal))
            cache.replace(entries, stale)
            assertNull(cache.get(personal))
            val fresh = cache.generation
            cache.replace(entries, fresh)
            assertEquals(personalData, cache.get(personal))
            assertNull(cache.get(work))
            eligible = null
            assertNull(cache.get(personal))
            eligible = 7L
            assertNull(cache.get(personal))
            assertTrue(changes >= 5)
        } finally {
            pending.cancel()
        }
    }

    @Test
    fun concurrentInvalidationsAdvanceGenerationAndRejectStaleReplacements() {
        val changes = AtomicInteger()
        val cache = BadgeCache({ 7L }) { changes.incrementAndGet() }
        val key = "qa.chatty" to 7L
        val original = BadgeData(3)
        cache.replace(mapOf(key to original))
        val stale = cache.generation
        val initialChanges = changes.get()
        val ready = CountDownLatch(8)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(8)
        try {
            val tasks = (0 until 8).map {
                executor.submit {
                    ready.countDown()
                    start.await()
                    repeat(40) { cache.invalidate() }
                }
            }
            ready.await()
            start.countDown()
            tasks.forEach { it.get() }
            assertEquals(stale + 320, cache.generation)
            assertEquals(initialChanges + 320, changes.get())
            cache.replace(mapOf(key to BadgeData(99)), stale)
            assertEquals(original, cache.get(key))
        } finally {
            start.countDown()
            executor.shutdownNow()
        }
    }

    @Suppress("DEPRECATION")
    private fun notification(id: Int, user: UserHandle, number: Int, title: String, packageName: String = "qa.chatty"): StatusBarNotification {
        val icon = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        val notification = Notification.Builder(context, "test")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText("Content $id")
            .setNumber(number)
            .setColor(Color.CYAN)
            .setLargeIcon(icon)
            .build()
        return StatusBarNotification(packageName, packageName, id, null, 10_000, 1, 0, notification, user, 0L)
    }
}
