package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DrawerPreferencesTest {
    private lateinit var sharedPrefs: SharedPreferences
    private lateinit var drawer: DrawerPreferences

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        sharedPrefs = context.getSharedPreferences("drawer-preferences-test", Context.MODE_PRIVATE)
        sharedPrefs.edit().clear().commit()
        drawer = DrawerPreferences(object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = sharedPrefs
        })
    }

    @After
    fun tearDown() {
        sharedPrefs.edit().clear().commit()
    }

    @Test
    fun legacyActivityKeysAreReadAndMalformedEntriesIgnored() {
        sharedPrefs.edit().putStringSet(
            "drawer_hidden_apps",
            setOf(
                "0/qa.personal/qa.personal.Main",
                "17/qa.work/qa.work.Main",
                "17/qa.work/qa.work.Main/extra",
                "17/qa.work/",
                "17//qa.work.Main",
                "not-a-serial/qa.work/qa.work.Main",
            ),
        ).commit()

        assertEquals(
            setOf(AppKey("qa.personal", "qa.personal.Main"), AppKey("qa.work", "qa.work.Main", 17)),
            drawer.hiddenApps,
        )
    }

    @Test
    fun writesRoundTripActivityKeysAndRejectInvalidKeysWithoutChangingSavedApps() {
        val saved = setOf(AppKey("qa.personal", "qa.personal.Main"), AppKey("qa.work", "qa.work.Main", 17))
        drawer.hiddenApps = saved
        assertEquals(saved, drawer.hiddenApps)

        val invalid = listOf(
            AppKey("qa.personal", "qa.personal.Main", shortcutId = "compose"),
            AppKey("qa.personal", "qa.personal.Main/extra"),
            AppKey("", "qa.personal.Main"),
        )
        for (key in invalid) {
            try {
                drawer.hiddenApps = saved + key
                fail("Invalid activity key should be rejected: $key")
            } catch (_: IllegalArgumentException) {
                assertEquals(saved, drawer.hiddenApps)
            }
        }
    }
}
