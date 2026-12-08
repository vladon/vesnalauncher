package dev.vladon.vesna.launcher.platform

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.DisplayMetrics
import android.view.View
import androidx.core.content.ContextCompat
import java.util.Calendar
import java.util.WeakHashMap

// Publisher metadata and hand levels: AOSP IconProvider and ClockDrawableWrapper,
// Apache-2.0, https://android.googlesource.com/platform/frameworks/libs/systemui/+/89da99e2435efec403883849efac27a137ae56f3/iconloaderlib/src/com/android/launcher3/icons/
private const val CLOCK_PREFIX = "com.android.launcher3."
private const val CLOCK_ICON = CLOCK_PREFIX + "LEVEL_PER_TICK_ICON_ROUND"
private const val HOUR_LAYER = CLOCK_PREFIX + "HOUR_LAYER_INDEX"
private const val MINUTE_LAYER = CLOCK_PREFIX + "MINUTE_LAYER_INDEX"
private const val SECOND_LAYER = CLOCK_PREFIX + "SECOND_LAYER_INDEX"
private const val DEFAULT_HOUR = CLOCK_PREFIX + "DEFAULT_HOUR"
private const val DEFAULT_MINUTE = CLOCK_PREFIX + "DEFAULT_MINUTE"
private const val DEFAULT_SECOND = CLOCK_PREFIX + "DEFAULT_SECOND"

internal data class ListedPublisherActivity(
    val component: ComponentName,
    val user: UserHandle,
    val applicationInfo: ApplicationInfo?,
    val activityInfo: ActivityInfo?,
)

private fun samePublisherArtifacts(packageName: String, first: ApplicationInfo?, second: ApplicationInfo?): Boolean {
    if (first == null || second == null || first.packageName != packageName || second.packageName != packageName) return false
    if (first.sourceDir.isNullOrBlank() || first.publicSourceDir.isNullOrBlank() ||
        first.sourceDir != second.sourceDir || first.publicSourceDir != second.publicSourceDir
    ) return false
    val splitCount = first.splitNames?.size ?: 0
    if (splitCount != (first.splitSourceDirs?.size ?: 0) || splitCount != (first.splitPublicSourceDirs?.size ?: 0)) return false
    fun same(firstPaths: Array<out String?>?, secondPaths: Array<out String?>?): Boolean =
        firstPaths.contentEquals(secondPaths) && (firstPaths?.all { !it.isNullOrBlank() } ?: true)
    return same(first.splitNames, second.splitNames) &&
        same(first.splitSourceDirs, second.splitSourceDirs) &&
        same(first.splitPublicSourceDirs, second.splitPublicSourceDirs)
}

private fun matchesPublisherActivity(component: ComponentName, activity: ActivityInfo): Boolean =
    activity.packageName == component.packageName && activity.name == component.className

private fun reusablePublisherActivity(component: ComponentName, application: ApplicationInfo, activity: ActivityInfo?): Boolean {
    val ownApplication = activity?.applicationInfo ?: return false
    return activity.enabled && ownApplication.enabled &&
        ownApplication.flags and ApplicationInfo.FLAG_SUSPENDED == 0 &&
        matchesPublisherActivity(component, activity) &&
        samePublisherArtifacts(component.packageName, application, ownApplication)
}

internal fun publisherLiveIconForActivity(
    context: Context,
    component: ComponentName,
    user: UserHandle,
    density: Int,
    listed: ListedPublisherActivity?,
    ownActivity: () -> ActivityInfo?,
    profileApplication: () -> ApplicationInfo?,
    profileAvailable: (UserHandle) -> Boolean,
    resourcesFor: (ApplicationInfo) -> Resources,
    profileBadge: () -> Drawable.ConstantState?,
    fallback: () -> Drawable,
    now: () -> Calendar = { Calendar.getInstance() },
): PublisherLiveIcon? {
    val ownUser = Process.myUserHandle()
    val isOwn = user == ownUser
    if (!isOwn && (listed == null || listed.user != user || listed.component != component || !profileAvailable(user))) return null

    val currentActivity = if (isOwn) ownActivity() else listed?.activityInfo
    val application = if (isOwn) currentActivity?.applicationInfo else profileApplication()
    if (application == null) return null
    if (!isOwn) {
        if (!samePublisherArtifacts(component.packageName, listed?.applicationInfo, application)) return null
        if (currentActivity != null &&
            (!matchesPublisherActivity(component, currentActivity) ||
                !samePublisherArtifacts(component.packageName, currentActivity.applicationInfo, application))
        ) return null
    }

    val calendarKey = "${component.packageName}.dynamic_icons"
    var calendarId = currentActivity?.metaData?.get(calendarKey) as? Int ?: 0
    var borrowedCalendar = false
    if (!isOwn && calendarId == 0 && profileAvailable(ownUser)) {
        val personal = ownActivity()
        if (reusablePublisherActivity(component, application, personal)) {
            calendarId = personal?.metaData?.get(calendarKey) as? Int ?: 0
            borrowedCalendar = calendarId != 0
        }
    }
    val clockId = application.metaData?.get(CLOCK_ICON) as? Int ?: 0
    if (calendarId == 0 && clockId == 0) return null
    val resources = try {
        resourcesFor(application)
    } catch (_: PackageManager.NameNotFoundException) {
        return null
    } catch (_: SecurityException) {
        return null
    }
    val badge = if (isOwn) null else try {
        profileBadge() ?: return null
    } catch (_: SecurityException) {
        return null
    }

    var icon: PublisherLiveIcon? = null
    if (calendarId != 0) {
        val source = calendarSource(resources, calendarId, density)
        if (source != null) icon = createCalendarLiveIcon(context, source, fallback(), badge, now)
    }
    if (icon == null && clockId != 0) {
        val clock = try {
            resources.getDrawableForDensity(clockId, density, null)
        } catch (_: Resources.NotFoundException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
        if (clock != null) icon = createClockLiveIcon(context, clock, application.metaData, badge, now)
    }
    if (icon == null) return null

    if (!isOwn) {
        // shortcut: same-path replacement is not atomic; use an atomic package snapshot if Android exposes one.
        if (!samePublisherArtifacts(component.packageName, application, profileApplication())) return null
        if (borrowedCalendar) {
            if (!profileAvailable(ownUser)) return null
            val personal = ownActivity()
            if (!reusablePublisherActivity(component, application, personal) ||
                personal?.metaData?.get(calendarKey) != calendarId || !profileAvailable(ownUser)
            ) return null
        }
        if (!profileAvailable(user)) return null
    }
    return icon
}

internal class PublisherIcons(private val context: Context, private val launcherApps: LauncherApps) {
    private val packageManager = context.packageManager
    private val userManager = context.getSystemService(UserManager::class.java)

    fun forActivity(
        component: ComponentName,
        user: UserHandle,
        density: Int,
        launcherActivity: LauncherActivityInfo? = null,
        savedActivity: ActivityInfo? = null,
        fallback: () -> Drawable,
    ): Drawable? {
        val listed = if (user == Process.myUserHandle()) null else {
            if (launcherActivity == null) return null
            try {
                ListedPublisherActivity(
                    launcherActivity.componentName,
                    launcherActivity.user,
                    launcherActivity.applicationInfo,
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) launcherActivity.activityInfo else null,
                )
            } catch (_: SecurityException) {
                return null
            }
        }
        return publisherLiveIconForActivity(
            context = context,
            component = component,
            user = user,
            density = density,
            listed = listed,
            ownActivity = {
                if (user == Process.myUserHandle() && savedActivity != null) {
                    savedActivity
                } else {
                    try {
                        packageManager.getActivityInfo(component, PackageManager.GET_META_DATA)
                    } catch (_: PackageManager.NameNotFoundException) {
                        null
                    } catch (_: SecurityException) {
                        null
                    }
                }
            },
            profileApplication = {
                try {
                    launcherApps.getApplicationInfo(component.packageName, PackageManager.GET_META_DATA, user)
                } catch (_: PackageManager.NameNotFoundException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            },
            profileAvailable = ::profileAvailable,
            resourcesFor = { packageManager.getResourcesForApplication(it) },
            profileBadge = { profileBadge(user, density) },
            fallback = fallback,
        )
    }

    private fun profileAvailable(user: UserHandle): Boolean {
        val users = userManager ?: return false
        return try {
            user in launcherApps.profiles && users.isUserRunning(user) &&
                users.isUserUnlocked(user) && !users.isQuietModeEnabled(user)
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalStateException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun profileBadge(user: UserHandle, density: Int): Drawable.ConstantState? {
        val size = (48 * density / DisplayMetrics.DENSITY_DEFAULT).coerceAtLeast(1)
        val transparent = BitmapDrawable(context.resources, Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888))
        transparent.setTargetDensity(density)
        return packageManager.getUserBadgedIcon(transparent, user).constantState
    }
}

internal fun calendarSource(resources: Resources, arrayId: Int, density: Int): ((Int) -> Drawable?)? {
    return try {
        if (resources.getResourceTypeName(arrayId) != "array") return null
        val array = resources.obtainTypedArray(arrayId)
        val ids = try {
            IntArray(31) { day -> if (day < array.length()) array.getResourceId(day, 0) else 0 }
        } finally {
            array.recycle()
        }
        val loadDay: (Int) -> Drawable? = { day ->
            val id = ids.getOrNull(day - 1) ?: 0
            if (id == 0) null else try {
                resources.getDrawableForDensity(id, density, null)
            } catch (_: Resources.NotFoundException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: UnsupportedOperationException) {
                null
            }
        }
        loadDay
    } catch (_: Resources.NotFoundException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: UnsupportedOperationException) {
        null
    }
}

internal data class ClockIconLevels(
    val hourIndex: Int,
    val minuteIndex: Int,
    val secondIndex: Int,
    val defaultHour: Int,
    val defaultMinute: Int,
    val defaultSecond: Int,
) {
    fun apply(foreground: LayerDrawable, time: Calendar) {
        val hour = time.get(Calendar.HOUR)
        val minute = time.get(Calendar.MINUTE)
        if (hourIndex >= 0) foreground.getDrawable(hourIndex).level = Math.floorMod(hour - defaultHour, 12) * 60 + minute
        if (minuteIndex >= 0) foreground.getDrawable(minuteIndex).level = hour * 60 + Math.floorMod(minute - defaultMinute, 60)
    }

    companion object {
        fun from(metadata: Bundle?, count: Int): ClockIconLevels? {
            if (metadata == null) return null
            fun index(key: String): Int = (metadata.get(key) as? Int ?: -1).takeIf { it in 0 until count } ?: -1
            fun initial(key: String, range: IntRange): Int? =
                if (!metadata.containsKey(key)) 0 else (metadata.get(key) as? Int)?.takeIf { it in range }
            val hour = index(HOUR_LAYER)
            val minute = index(MINUTE_LAYER)
            var second = index(SECOND_LAYER)
            if (hour < 0 && minute < 0 || hour >= 0 && hour == minute) return null
            if (second == hour || second == minute) second = -1
            return ClockIconLevels(
                hour, minute, second,
                initial(DEFAULT_HOUR, 0..12) ?: return null,
                initial(DEFAULT_MINUTE, 0..59) ?: return null,
                initial(DEFAULT_SECOND, 0..59) ?: return null,
            )
        }
    }
}

internal sealed interface LiveSource {
    class CalendarSource(val load: (Int) -> Drawable?, val fallback: Drawable.ConstantState) : LiveSource
    class ClockSource(val icon: Drawable.ConstantState, val levels: ClockIconLevels) : LiveSource
}

internal class LiveIconState(
    val context: Context,
    val source: LiveSource,
    val badge: Drawable.ConstantState?,
    val now: () -> Calendar,
) : Drawable.ConstantState() {
    override fun newDrawable(): Drawable = PublisherLiveIcon(this)
    override fun newDrawable(res: Resources?): Drawable = newDrawable()
    override fun getChangingConfigurations(): Int = 0
}

internal fun createCalendarLiveIcon(
    context: Context,
    loadDay: (Int) -> Drawable?,
    fallback: Drawable,
    badge: Drawable.ConstantState? = null,
    now: () -> Calendar = { Calendar.getInstance() },
): PublisherLiveIcon? {
    val fallbackState = fallback.constantState ?: return null
    val today = now().get(Calendar.DAY_OF_MONTH)
    if (loadDay(today) == null && (1..31).all { it == today || loadDay(it) == null }) return null
    return PublisherLiveIcon(LiveIconState(context.applicationContext, LiveSource.CalendarSource(loadDay, fallbackState), badge, now))
}

internal fun createClockLiveIcon(
    context: Context,
    icon: Drawable,
    metadata: Bundle?,
    badge: Drawable.ConstantState? = null,
    now: () -> Calendar = { Calendar.getInstance() },
): PublisherLiveIcon? {
    val adaptive = icon as? AdaptiveIconDrawable ?: return null
    val foreground = adaptive.foreground as? LayerDrawable ?: return null
    val levels = ClockIconLevels.from(metadata, foreground.numberOfLayers) ?: return null
    if ((levels.hourIndex >= 0 && foreground.getDrawable(levels.hourIndex) == null) ||
        (levels.minuteIndex >= 0 && foreground.getDrawable(levels.minuteIndex) == null) ||
        (levels.secondIndex >= 0 && foreground.getDrawable(levels.secondIndex) == null)
    ) return null
    val iconState = adaptive.constantState ?: return null
    return PublisherLiveIcon(LiveIconState(context.applicationContext, LiveSource.ClockSource(iconState, levels), badge, now))
}

/** Clones retain their own artwork and badge; ticks only invalidate attached views. */
internal class PublisherLiveIcon internal constructor(private val liveState: LiveIconState) :
    AdaptiveIconDrawable(ColorDrawable(Color.TRANSPARENT), ColorDrawable(Color.TRANSPARENT)) {
    private var currentDay = 0
    private var currentClockMinute = -1
    private var artwork: Drawable = when (val source = liveState.source) {
        is LiveSource.CalendarSource -> source.fallback.newDrawable().mutate()
        is LiveSource.ClockSource -> {
            val icon = source.icon.newDrawable().mutate() as AdaptiveIconDrawable
            if (source.levels.secondIndex >= 0) {
                (icon.foreground as LayerDrawable).setDrawable(source.levels.secondIndex, null)
            }
            icon
        }
    }
    private val badge = liveState.badge?.newDrawable()?.mutate()
    private var currentAlpha = 255
    private var currentFilter: ColorFilter? = null
    private var shapePaint: Paint? = null

    init {
        artwork.callback = this
        badge?.callback = this
    }

    private fun prepare() {
        val time = liveState.now()
        when (val source = liveState.source) {
            is LiveSource.CalendarSource -> {
                val day = time.get(Calendar.DAY_OF_MONTH)
                if (currentDay != day) {
                    artwork.callback = null
                    artwork = (source.load(day) ?: source.fallback.newDrawable()).mutate()
                    artwork.callback = this
                    artwork.bounds = bounds
                    artwork.state = state
                    artwork.level = level
                    artwork.layoutDirection = layoutDirection
                    artwork.alpha = currentAlpha
                    artwork.colorFilter = currentFilter
                    artwork.setVisible(isVisible, false)
                    currentDay = day
                }
            }
            is LiveSource.ClockSource -> {
                val foreground = (artwork as AdaptiveIconDrawable).foreground as LayerDrawable
                source.levels.apply(foreground, time)
                currentClockMinute = time.get(Calendar.HOUR) * 60 + time.get(Calendar.MINUTE)
            }
        }
        LiveIconTicker.watch(this, liveState.context)
    }

    override fun draw(canvas: Canvas) {
        prepare()
        artwork.bounds = bounds
        artwork.draw(canvas)
        drawBadge(canvas, bounds)
    }

    internal fun drawShaped(canvas: Canvas, mask: Path, layerBounds: Rect, iconBounds: Rect) {
        prepare()
        val adaptive = artwork as? AdaptiveIconDrawable
        if (adaptive == null) {
            artwork.bounds = iconBounds
            artwork.draw(canvas)
        } else {
            val checkpoint = if (currentAlpha == 255 && currentFilter == null) {
                canvas.save()
            } else {
                val paint = (shapePaint ?: Paint().also { shapePaint = it }).apply {
                    alpha = currentAlpha
                    colorFilter = currentFilter
                }
                canvas.saveLayer(iconBounds.left.toFloat(), iconBounds.top.toFloat(), iconBounds.right.toFloat(), iconBounds.bottom.toFloat(), paint)
            }
            canvas.clipPath(mask)
            adaptive.background?.let { it.bounds = layerBounds; it.draw(canvas) }
            adaptive.foreground?.let { it.bounds = layerBounds; it.draw(canvas) }
            canvas.restoreToCount(checkpoint)
        }
        drawBadge(canvas, iconBounds)
    }

    private fun drawBadge(canvas: Canvas, bounds: Rect) {
        badge?.let { it.bounds = bounds; it.draw(canvas) }
    }

    internal fun isDisplayed(): Boolean {
        if (!isVisible) return false
        var owner = callback
        while (owner is Drawable) {
            if (!owner.isVisible) return false
            owner = owner.callback
        }
        val view = owner as? View ?: return false
        return view.isAttachedToWindow && view.isShown && view.windowVisibility == View.VISIBLE
    }

    internal fun timeChanged() {
        val time = liveState.now()
        val changed = when (liveState.source) {
            is LiveSource.CalendarSource -> currentDay != time.get(Calendar.DAY_OF_MONTH)
            is LiveSource.ClockSource -> currentClockMinute != time.get(Calendar.HOUR) * 60 + time.get(Calendar.MINUTE)
        }
        if (changed) invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) { super.onBoundsChange(bounds); artwork.bounds = bounds }
    override fun getIntrinsicWidth(): Int = artwork.intrinsicWidth
    override fun getIntrinsicHeight(): Int = artwork.intrinsicHeight
    override fun getOutline(outline: Outline) = artwork.getOutline(outline)
    override fun isStateful(): Boolean = artwork.isStateful
    override fun onStateChange(state: IntArray): Boolean = artwork.setState(state)
    override fun onLevelChange(level: Int): Boolean = artwork.setLevel(level)
    override fun onLayoutDirectionChanged(layoutDirection: Int): Boolean = artwork.setLayoutDirection(layoutDirection)
    override fun setAlpha(alpha: Int) { currentAlpha = alpha; artwork.alpha = alpha; badge?.alpha = alpha }
    override fun getAlpha(): Int = currentAlpha
    override fun setColorFilter(colorFilter: ColorFilter?) { currentFilter = colorFilter; artwork.colorFilter = colorFilter; badge?.colorFilter = colorFilter }
    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        artwork.setVisible(visible, restart)
        badge?.setVisible(visible, restart)
        if (visible) { if (changed && isDisplayed()) invalidateSelf() } else LiveIconTicker.forget(this)
        return changed
    }
    override fun getConstantState(): Drawable.ConstantState = liveState
    override fun mutate(): Drawable = this
    @Deprecated("Deprecated in Java") override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

internal object LiveIconTicker {
    private val icons = WeakHashMap<PublisherLiveIcon, Unit>()
    private var registeredContext: Context? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refresh()
        }
    }

    @Synchronized
    fun refresh() {
        val iterator = icons.keys.iterator()
        while (iterator.hasNext()) {
            val icon = iterator.next()
            if (icon.isDisplayed()) icon.timeChanged() else iterator.remove()
        }
        unregisterIfEmpty()
    }

    @Synchronized
    fun watch(icon: PublisherLiveIcon, context: Context) {
        if (!icon.isDisplayed()) return
        if (registeredContext == null) {
            val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
                addAction(Intent.ACTION_DATE_CHANGED)
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            registeredContext = context
        }
        icons[icon] = Unit
    }

    @Synchronized
    fun forget(icon: PublisherLiveIcon) {
        icons.remove(icon)
        unregisterIfEmpty()
    }

    private fun unregisterIfEmpty() {
        if (icons.isNotEmpty()) return
        registeredContext?.unregisterReceiver(receiver)
        registeredContext = null
    }
}
