package dev.vladon.vesna.launcher.platform

import android.content.pm.PackageManager
import android.os.Looper
import android.os.Process
import android.os.UserManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.apps.AppKey
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class SearchPackageTimeReaderTest {
    @Test
    fun deduplicatesPersonalPackagesAndNeverCopiesPersonalInstallTimeToWork() = runBlocking {
        val personal = AppKey("shared", "Main", 42)
        val secondActivity = personal.copy(className = "Other")
        val work = personal.copy(userSerial = 77)
        val workOnly = AppKey("work-only", "Main", 77)
        val inaccessiblePersonal = AppKey("other", "Main", 99)
        val otherWork = inaccessiblePersonal.copy(userSerial = 77)
        val shortcut = personal.copy(shortcutId = "route")
        val calls = mutableListOf<String>()
        var onMain = false
        val reader = SearchPackageTimeReader({ 42L }) { packageName ->
            calls += packageName
            onMain = Looper.myLooper() == Looper.getMainLooper()
            SearchPackageTimes(100, 200)
        }

        val times = reader.read(
            listOf(personal, personal, secondActivity, work, workOnly, inaccessiblePersonal, otherWork, shortcut),
            setOf(42L, 77L),
        )
        assertEquals(listOf("shared"), calls)
        assertFalse(onMain)
        assertEquals(setOf(personal, secondActivity, work, workOnly, otherWork), times.keys)
        assertEquals(SearchPackageTimes(100, 200), times[personal])
        assertEquals(SearchPackageTimes(100, 200), times[secondActivity])
        assertEquals(SearchPackageTimes(null, 200), times[work])
        assertEquals(SearchPackageTimes(null, null), times[workOnly])
        assertEquals(SearchPackageTimes(null, null), times[otherWork])
    }

    @Test
    fun unavailableAndSentinelTimesRemainUnknownButUnexpectedFailuresPropagate() = runBlocking {
        val zero = AppKey("zero", "Main", 42)
        val sentinel = AppKey("sentinel", "Main", 42)
        val missing = AppKey("missing", "Main", 42)
        val denied = AppKey("denied", "Main", 42)
        val reader = SearchPackageTimeReader({ 42L }) { name ->
            when (name) {
                "zero" -> SearchPackageTimes(0, -1)
                "sentinel" -> SearchPackageTimes(Long.MAX_VALUE, 5)
                "missing" -> throw PackageManager.NameNotFoundException(name)
                else -> throw SecurityException(name)
            }
        }
        val times = reader.read(listOf(zero, sentinel, missing, denied), setOf(42L))
        assertEquals(SearchPackageTimes(null, null), times[zero])
        assertEquals(SearchPackageTimes(null, 5), times[sentinel])
        assertEquals(SearchPackageTimes(null, null), times[missing])
        assertEquals(SearchPackageTimes(null, null), times[denied])

        val broken = SearchPackageTimeReader({ 42L }) { throw IllegalStateException("broken lookup") }
        assertThrows(IllegalStateException::class.java) { runBlocking { broken.read(listOf(zero), setOf(42L)) } }
        Unit
    }

    @Test
    fun unknownCallingSerialDoesNotQueryOrBorrowAnotherProfilesTimes() = runBlocking {
        val key = AppKey("shared", "Main", 42)
        val reader = SearchPackageTimeReader({ -1L }) { error("lookup must not run") }
        assertEquals(SearchPackageTimes(null, null), reader.read(listOf(key), setOf(42L))[key])
    }

    @Test
    fun changingEligibilityDuringLookupDoesNotCaptureNewlyEligibleKeys() = runBlocking {
        val personal = AppKey("shared", "Main", 42)
        val work = personal.copy(userSerial = 77)
        val newlyEligible = personal.copy(userSerial = 88)
        val eligible = mutableSetOf(42L, 77L)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val reader = SearchPackageTimeReader({ 42L }) {
            started.countDown()
            check(release.await(5, TimeUnit.SECONDS))
            SearchPackageTimes(100, 200)
        }
        val pending = async(start = CoroutineStart.UNDISPATCHED) {
            reader.read(listOf(personal, work, newlyEligible), eligible)
        }
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS))
            eligible.remove(77L)
            eligible.add(88L)
        } finally {
            release.countDown()
        }
        val captured = pending.await()
        assertEquals(setOf(personal, work), captured.keys)
        assertEquals(SearchPackageTimes(null, 200), captured[work])
        assertFalse(newlyEligible in captured)
    }

    @Suppress("DEPRECATION")
    @Test
    fun realCallingProfileUsesProcessUserSerialAndPublicPackageInfo() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val key = AppKey(context.packageName, "Main", serial)
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val result = SearchPackageTimeReader(context).read(listOf(key), setOf(serial))
        assertEquals(
            SearchPackageTimes(info.firstInstallTime.knownSearchTime(), info.lastUpdateTime.knownSearchTime()),
            result[key],
        )
    }
}
