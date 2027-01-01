package dev.vladon.vesna.launcher.ui

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.HomeBarAction
import dev.vladon.vesna.launcher.settings.HomeSearchAppearance
import dev.vladon.vesna.launcher.settings.HomeSearchOptions
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.SurfaceStyle
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.settings.launchHomeGoogleSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class HomeBarActionsTest {
    @Test
    fun selectedButtonsDispatchAndRemainReachableAfterRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val file = "home-bar-actions-${UUID.randomUUID()}"
        val raw = target.getSharedPreferences(file, Context.MODE_PRIVATE)
        val ordered = listOf(
            HomeBarAction.WEATHER, HomeBarAction.ASSISTANT, HomeBarAction.VOICE,
            HomeBarAction.STORE, HomeBarAction.GOOGLE, HomeBarAction.DRAWER, HomeBarAction.DATE,
        )
        raw.edit().putBoolean("gesture_defaults_initialized", true).commit()
        WorkspacePreferences(raw).homeSearchBarActions = ordered
        val attempts = mutableListOf<Intent>()
        var drawerOpens = 0
        var successfulLaunches = 0
        var missing = false
        var forbidden = false
        lateinit var bar: LinearLayout
        try {
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                fun attach(activity: SettingsActivity) {
                    val context = object : ContextWrapper(activity) {
                        override fun getSharedPreferences(name: String?, mode: Int) = target.getSharedPreferences(file, mode)
                        override fun startActivity(intent: Intent) {
                            attempts.add(Intent(intent))
                            if (missing) throw ActivityNotFoundException()
                            if (forbidden) throw SecurityException()
                        }
                    }
                    bar = LayoutInflater.from(context).cloneInContext(context)
                        .inflate(R.layout.view_home_search_bar, null) as LinearLayout
                    bindHomeBarActions(bar, WorkspacePreferences(raw).homeSearchBarActions, { successfulLaunches++ }) { drawerOpens++ }
                    applyHomeSearchBarStyle(bar, SurfaceStyle())
                    activity.addContentView(bar, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        (48 * activity.resources.displayMetrics.density + .5f).toInt(),
                    ))
                }
                scenario.onActivity(::attach)
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    fun click(action: HomeBarAction) {
                        val button = requireNotNull(bar.findViewWithTag<View>("home:bar-action:${action.name}"))
                        assertTrue(button.isClickable && button.isFocusable)
                        assertTrue(button.performClick())
                    }
                    assertTrue(bar.hasWindowFocus())
                    listOf(HomeBarAction.WEATHER, HomeBarAction.ASSISTANT, HomeBarAction.VOICE,
                        HomeBarAction.DRAWER, HomeBarAction.DATE).forEach(::click)
                    assertEquals(1, drawerOpens)
                    assertEquals(4, attempts.size)
                    assertEquals(4, successfulLaunches)
                    assertEquals(Intent.ACTION_WEB_SEARCH, attempts[0].action)
                    assertEquals(target.getString(R.string.drawer_bar_weather), attempts[0].getStringExtra(SearchManager.QUERY))
                    assertEquals(Intent.ACTION_ASSIST, attempts[1].action)
                    assertEquals(RecognizerIntent.ACTION_WEB_SEARCH, attempts[2].action)
                    assertTrue(attempts[3].selector!!.hasCategory(Intent.CATEGORY_APP_CALENDAR))
                    for ((action, packageName) in listOf(
                        HomeBarAction.STORE to "com.android.vending",
                        HomeBarAction.GOOGLE to "com.google.android.googlequicksearchbox",
                    )) {
                        val launch = bar.context.packageManager.getLaunchIntentForPackage(packageName)
                        val before = attempts.size
                        click(action)
                        if (launch == null) assertEquals(before, attempts.size)
                        else {
                            assertEquals(before + 1, attempts.size)
                            assertEquals(launch.component, attempts.last().component)
                        }
                    }
                    val successesBeforeFailure = successfulLaunches
                    missing = true
                    click(HomeBarAction.VOICE)
                    launchHomeGoogleSearch(bar.context)
                    assertEquals(Intent.ACTION_WEB_SEARCH, attempts.last().action)
                    assertEquals("com.google.android.googlequicksearchbox", attempts.last().`package`)
                    missing = false
                    forbidden = true
                    click(HomeBarAction.ASSISTANT)
                    click(HomeBarAction.WEATHER)
                    launchHomeGoogleSearch(bar.context)
                    assertEquals("com.google.android.googlequicksearchbox", attempts.last().`package`)
                    assertEquals(successesBeforeFailure, successfulLaunches)
                    forbidden = false
                }
                scenario.recreate()
                scenario.onActivity(::attach)
                instrumentation.waitForIdleSync()
                scenario.onActivity {
                    val strip = requireNotNull(bar.findViewWithTag<ViewGroup>("home:bar-actions"))
                    val row = strip.getChildAt(0) as LinearLayout
                    assertEquals(ordered.map { "home:bar-action:${it.name}" },
                        (0 until row.childCount).map { row.getChildAt(it).tag })
                    for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                        for (vertical in listOf(false, true)) {
                            bar.layoutDirection = direction
                            bar.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                            if (vertical) configureLandscapeHomeSearchBar(bar) else {
                                bar.findViewById<View>(R.id.home_search_action).layoutParams =
                                    LinearLayout.LayoutParams(0, (48 * bar.resources.displayMetrics.density + .5f).toInt(), 1f)
                            }
                            bindHomeBarActions(bar, WorkspacePreferences(raw).homeSearchBarActions, { successfulLaunches++ }) { drawerOpens++ }
                            applyHomeSearchBarStyle(bar, SurfaceStyle(), HomeSearchAppearance(wireframe = true), options = HomeSearchOptions(monochrome = true))
                            val density = bar.resources.displayMetrics.density
                            val width = ((if (vertical) 48 else 240) * density + .5f).toInt()
                            val height = ((if (vertical) 240 else 48) * density + .5f).toInt()
                            bar.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                            bar.layout(0, 0, width, height)
                            val search = bar.findViewById<View>(R.id.home_search_action)
                            val targetSize = (48 * density + .5f).toInt()
                            assertTrue(if (vertical) search.height >= targetSize else search.width >= targetSize)
                            val ink = requireNotNull(bar.findViewById<ImageView>(R.id.home_assistant).imageTintList).defaultColor
                            for (action in ordered) {
                                val button = requireNotNull(bar.findViewWithTag<View>("home:bar-action:${action.name}"))
                                assertEquals(targetSize, button.width)
                                assertEquals(targetSize, button.height)
                                assertNotNull(button.contentDescription)
                                val image = button as ImageView
                                assertEquals(ink, requireNotNull(image.imageTintList).defaultColor)
                                assertNotNull(image.background)
                            }
                            if (!vertical) {
                                val first = requireNotNull(bar.findViewWithTag<View>("home:bar-action:WEATHER"))
                                val second = requireNotNull(bar.findViewWithTag<View>("home:bar-action:ASSISTANT"))
                                assertTrue(if (direction == View.LAYOUT_DIRECTION_RTL) first.left > second.left else first.left < second.left)
                            }
                        }
                    }
                    val drawer = requireNotNull(bar.findViewWithTag<View>("home:bar-action:DRAWER"))
                    assertTrue(drawer.performClick())
                    assertEquals(2, drawerOpens)
                    assertFalse(WorkspacePreferences(raw).homeSearchGoogleInterface)
                }
            }
        } finally {
            target.deleteSharedPreferences(file)
        }
    }
}
