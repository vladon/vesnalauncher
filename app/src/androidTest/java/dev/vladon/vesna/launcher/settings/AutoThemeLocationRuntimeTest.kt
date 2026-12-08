package dev.vladon.vesna.launcher.settings

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.ui.HomeActivity
import java.time.Instant
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoThemeLocationRuntimeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val keys = listOf(AppearancePreferences.THEME_MODE, AppearancePreferences.LOCATION_ENHANCEMENT)
    private lateinit var saved: Map<String, *>
    private val fake = FakeAutoLocationProvider()
    private val elapsed = 10_000_000L
    private lateinit var originalNow: () -> java.time.ZonedDateTime

    @Before
    fun setUp() {
        saved = raw.all.filterKeys { it in keys }
        originalNow = ThemeTimeSource.nowZoned
        ThemeTimeSource.nowZoned = { Instant.parse("2024-03-20T12:00:00Z").atZone(ZoneId.of("Europe/London")) }
        fake.last = AutoLocationFix(35.68, 139.69, elapsed - 1_000)
        AutoThemeLocation.installForTest(AutoLocationController(fake) { elapsed })
        AppearancePreferences(context).apply { themeMode = ThemeMode.AUTO; locationEnhancement = true }
    }

    @After
    fun tearDown() {
        AutoThemeLocation.installForTest(null)
        ThemeTimeSource.nowZoned = originalNow
        raw.edit().apply {
            keys.forEach { remove(it) }
            saved.forEach { (key, value) ->
                when (value) {
                    is String -> putString(key, value)
                    is Boolean -> putBoolean(key, value)
                }
            }
        }.commit()
    }

    @Test
    fun settingsReactsToPermissionLocationAndForegroundChanges() = verifyRuntime(SettingsActivity::class.java) { it.onThemeTimeChanged() }

    @Test
    fun homeReactsToPermissionLocationAndForegroundChanges() = verifyRuntime(HomeActivity::class.java) { it.onThemeTimeChanged() }

    @Test
    fun freshControllerUsesPersistedOptInAndRecentFixOnActivityLaunch() {
        fake.permitted = true
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertTrue(AppearancePreferences(it).locationEnhancement)
                assertNight(it, true)
            }
        }
        assertFalse(fake.watching)
        AutoThemeLocation.installForTest(AutoLocationController(fake) { elapsed })
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertTrue(AppearancePreferences(it).locationEnhancement)
                assertNight(it, true)
            }
        }
    }

    private fun <T : Activity> verifyRuntime(type: Class<T>, timeChanged: (T) -> Unit) {
        ActivityScenario.launch(type).use { scenario ->
            scenario.onActivity { assertNight(it, false) }
            assertEquals(0, fake.requests)

            scenario.onActivity { fake.permitted = true; fake.change() }
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertNight(it, true) }

            scenario.onActivity { fake.permitted = false; fake.change() }
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertNight(it, false) }

            scenario.onActivity { fake.permitted = true; fake.change() }
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertNight(it, true) }

            scenario.moveToState(Lifecycle.State.CREATED)
            assertFalse(fake.watching)
            fake.locationEnabled = false
            scenario.moveToState(Lifecycle.State.RESUMED)
            instrumentation.waitForIdleSync()
            scenario.onActivity { assertNight(it, false) }

            scenario.onActivity {
                AppearancePreferences(it).locationEnhancement = false
                timeChanged(it)
            }
            instrumentation.waitForIdleSync()
            assertFalse(fake.watching)
            assertFalse(AppearancePreferences(context).locationEnhancement)
            assertEquals(0, fake.requests)
        }
    }

    private fun assertNight(activity: Activity, dark: Boolean) {
        val night = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        assertEquals(if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO, night)
    }
}

internal class FakeAutoLocationProvider : AutoLocationProvider {
    var permitted = false
    var locationEnabled = true
    var watching = false
    var requests = 0
    var last: AutoLocationFix? = null
    private var changed: (() -> Unit)? = null
    var result: ((AutoLocationFix?) -> Unit)? = null

    override fun hasPermission() = permitted
    override fun isLocationEnabled() = locationEnabled
    override fun lastKnown() = last
    override fun watch(onChanged: () -> Unit) { watching = true; changed = onChanged }
    override fun unwatch() { watching = false; changed = null }
    override fun request(onResult: (AutoLocationFix?) -> Unit): Boolean { requests++; result = onResult; return true }
    override fun cancel() { result = null }
    fun change() { changed?.invoke() }
}
