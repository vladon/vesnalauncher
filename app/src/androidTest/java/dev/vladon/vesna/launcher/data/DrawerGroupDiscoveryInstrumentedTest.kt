package dev.vladon.vesna.launcher.data

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerGroupDiscoveryInstrumentedTest {
    private val telecomFeature = if (Build.VERSION.SDK_INT >= 33) PackageManager.FEATURE_TELECOM else PackageManager.FEATURE_TELEPHONY

    @Test
    fun missingServiceProfileOrPackageMakesTheSnapshotIncomplete() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val noLauncher = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.LAUNCHER_APPS_SERVICE) null else super.getSystemService(name)
        }
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val noLauncherProfileAccess = drawerProfileAccess(noLauncher)
        assertFalse(noLauncherProfileAccess.complete)
        assertFalse(noLauncherProfileAccess.inventoryComplete)
        assertTrue(noLauncherProfileAccess.availableSerials.isEmpty())
        assertTrue(serial in noLauncherProfileAccess.reportedSerials)
        val withoutService = discoverDrawerGroups(noLauncher, emptyList())
        assertFalse(withoutService.complete)
        assertEquals(DrawerSmartCategory.entries.toSet(), withoutService.members.keys)

        val baselineProfileAccess = drawerProfileAccess(context)
        val missingProfileAccess = drawerProfileAccess(context, setOf(Long.MAX_VALUE))
        assertEquals(baselineProfileAccess.inventoryComplete, missingProfileAccess.inventoryComplete)
        assertFalse(missingProfileAccess.complete)
        assertFalse(Long.MAX_VALUE in missingProfileAccess.availableSerials)
        val missingProfile = LauncherApp(AppKey(context.packageName, "Main", Long.MAX_VALUE), "Missing profile")
        assertFalse(discoverDrawerGroups(context, listOf(missingProfile)).complete)

        val missingPackage = "dev.vladon.fixture.missing" + UUID.randomUUID().toString().replace("-", "")
        val missing = LauncherApp(AppKey(missingPackage, "Main", serial), "Missing package")
        assertFalse(discoverDrawerGroups(context, listOf(missing)).complete)
    }

    @Test
    fun onlyExplicitManagedTypesBecomeWorkRegardlessOfProfileOrder() {
        val clone = drawerProfileType(UserManager.USER_TYPE_PROFILE_CLONE)
        val work = drawerProfileType(UserManager.USER_TYPE_PROFILE_MANAGED)
        val privateType = drawerProfileType(UserManager.USER_TYPE_PROFILE_PRIVATE)
        val unknown = drawerProfileType(null)
        assertEquals(DrawerProfileType.OTHER, clone)
        assertEquals(DrawerProfileType.OTHER, privateType)
        assertEquals(DrawerProfileType.UNKNOWN, unknown)
        assertEquals(22L, drawerWorkSerial(linkedMapOf(1L to clone, 2L to unknown, 22L to work, 3L to privateType)))
        assertEquals(22L, drawerWorkSerial(linkedMapOf(22L to work, 1L to clone)))
        assertNull(drawerWorkSerial(mapOf(1L to clone, 2L to unknown, 3L to privateType)))
        assertNull(drawerWorkSerial(mapOf(2L to drawerProfileType("future.profile.type"))))
    }

    @Test
    fun stopAndQuietSignalsMaskUntilTheirOwnMatchingStartAndFilterIsVersionGuarded() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val handle = UserHandle.getUserHandleForUid(2_000_000_000)
        val personal = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val serial = personal + 1_000_000
        val access = DrawerProfileAccess(
            setOf(personal, serial), true, personalSerial = personal, workSerial = serial,
        )
        val lifecycle = DrawerProfileLifecycle { _, _ -> serial }
        fun send(action: String) = lifecycle.onReceive(context, Intent(action).putExtra(Intent.EXTRA_USER, handle))
        lifecycle.onReceive(context, Intent(Intent.ACTION_PROFILE_INACCESSIBLE).putExtra(Intent.EXTRA_USER, Process.myUserHandle()))
        assertEquals(access, lifecycle.mask(access))
        send(Intent.ACTION_PROFILE_INACCESSIBLE)
        val stoppedRevision = lifecycle.revision
        assertEquals(setOf(personal), lifecycle.mask(access).availableSerials)
        assertFalse(lifecycle.mask(access).complete)
        send(Intent.ACTION_PROFILE_AVAILABLE)
        assertEquals(setOf(personal), lifecycle.mask(access).availableSerials)
        send(Intent.ACTION_PROFILE_ACCESSIBLE)
        assertEquals(access, lifecycle.mask(access))
        assertTrue(lifecycle.revision > stoppedRevision)
        send(Intent.ACTION_MANAGED_PROFILE_UNAVAILABLE)
        assertEquals(setOf(personal), lifecycle.mask(access).availableSerials)
        assertEquals(setOf(serial), lifecycle.mask(access).quietSerials)
        val temporarilyUnknown = access.copy(
            availableSerials = setOf(personal), complete = false,
            reportedSerials = setOf(personal), unidentifiedSerials = setOf(serial), workSerial = null,
        )
        assertEquals(setOf(serial), lifecycle.mask(temporarilyUnknown).quietSerials)
        send(Intent.ACTION_PROFILE_ACCESSIBLE)
        assertEquals(setOf(personal), lifecycle.mask(access).availableSerials)
        send(Intent.ACTION_MANAGED_PROFILE_AVAILABLE)
        assertEquals(access, lifecycle.mask(access))
        lifecycle.onReceive(context, Intent(Intent.ACTION_PROFILE_INACCESSIBLE))
        assertEquals(setOf(personal), lifecycle.mask(access).availableSerials)
        lifecycle.clear()
        assertEquals(access, lifecycle.mask(access))
        val unresolved = DrawerProfileLifecycle { _, _ -> null }
        unresolved.onReceive(context, Intent(Intent.ACTION_PROFILE_INACCESSIBLE).putExtra(Intent.EXTRA_USER, handle))
        assertEquals(setOf(personal), unresolved.mask(access).availableSerials)
        unresolved.onReceive(context, Intent(Intent.ACTION_MANAGED_PROFILE_AVAILABLE).putExtra(Intent.EXTRA_USER, handle))
        assertEquals(setOf(personal), unresolved.mask(access).availableSerials)
        unresolved.onReceive(context, Intent(Intent.ACTION_PROFILE_ACCESSIBLE).putExtra(Intent.EXTRA_USER, handle))
        assertEquals(access, unresolved.mask(access))
        val filter = drawerProfileIntentFilter()
        assertEquals(Build.VERSION.SDK_INT >= 31, filter.hasAction(Intent.ACTION_PROFILE_INACCESSIBLE))
        assertEquals(Build.VERSION.SDK_INT >= 31, filter.hasAction(Intent.ACTION_PROFILE_ACCESSIBLE))
        assertEquals(Build.VERSION.SDK_INT >= 35, filter.hasAction(Intent.ACTION_PROFILE_UNAVAILABLE))
        assertEquals(Build.VERSION.SDK_INT >= 35, filter.hasAction(Intent.ACTION_PROFILE_AVAILABLE))
    }

    @Test
    fun visibleCurrentPhoneAndSmsDefaultsAreSocial() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("All profiles must be available", drawerProfileAccess(context).complete)
        val user = Process.myUserHandle()
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(user)
        val launcher = requireNotNull(context.getSystemService(LauncherApps::class.java))
        val pm = context.packageManager
        val messagingFeature = if (Build.VERSION.SDK_INT >= 33) {
            PackageManager.FEATURE_TELEPHONY_MESSAGING
        } else PackageManager.FEATURE_TELEPHONY
        val defaults = setOfNotNull(
            if (pm.hasSystemFeature(telecomFeature)) context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage else null,
            if (pm.hasSystemFeature(messagingFeature)) Telephony.Sms.getDefaultSmsPackage(context) else null,
        )
        val apps = defaults.mapNotNull { pkg ->
            val activity = launcher.getActivityList(pkg, user).firstOrNull() ?: return@mapNotNull null
            LauncherApp(AppKey(pkg, activity.componentName.className, serial), pkg)
        }
        assumeTrue("No visible default phone or SMS launcher activity", apps.isNotEmpty())
        val discovery = discoverDrawerGroups(context, apps)
        assertTrue(discovery.complete)
        assertEquals(apps.map { it.key }.toSet(), discovery.members.getValue(DrawerSmartCategory.SOCIAL).toSet())
    }

    @Test
    fun deniedDialerLookupMakesDiscoveryIncomplete() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("Telecom must be supported", context.packageManager.hasSystemFeature(telecomFeature))
        assumeTrue("All profiles must be available", drawerProfileAccess(context).complete)
        val denied = object : ContextWrapper(context) {
            override fun getSystemService(name: String): Any? =
                if (name == Context.TELECOM_SERVICE) throw SecurityException() else super.getSystemService(name)
        }
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val app = LauncherApp(AppKey(context.packageName, "Main", serial), "Own package")
        assertFalse(discoverDrawerGroups(denied, listOf(app)).complete)
    }

    @Test
    fun readableUndefinedCategoryIsCompleteAndUnclassified() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("All profiles must be available for this platform probe", drawerProfileAccess(context).complete)
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val app = LauncherApp(AppKey(context.packageName, "Main", serial), "Own package")
        val discovery = discoverDrawerGroups(context, listOf(app))
        assertTrue(discovery.complete)
        if (context.applicationInfo.category == ApplicationInfo.CATEGORY_UNDEFINED) {
            assertTrue(discovery.members.values.none { app.key in it })
        }
    }
}
