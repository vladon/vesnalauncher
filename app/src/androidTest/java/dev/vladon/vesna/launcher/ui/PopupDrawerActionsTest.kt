package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.Intent
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.LinearLayout
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.settings.DrawerLayoutMode
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.DrawerTabBarPlacement
import dev.vladon.vesna.launcher.settings.PopupActionVisibility
import dev.vladon.vesna.launcher.settings.PopupMenuPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PopupDrawerActionsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation = instrumentation.uiAutomation
    private val raw = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
    private val keys = setOf(
        DrawerPreferences.HIDDEN_APPS, "workspace_layout_locked", "badge_popup_content", "gesture_hint_shown",
        "drawer_layout_mode", "drawer_tab_bar_placement", "drawer_remember_position",
        DrawerPreferences.WORK_APPS_IN_OWN_TAB, "drawer_work_tab",
        DrawerPreferences.GRID, DrawerPreferences.LABELS_INITIALIZED, DrawerPreferences.LABEL_VISIBLE,
        DrawerPreferences.LABEL_FONT_SCALE_PERCENT, DrawerPreferences.LABEL_FONT, DrawerPreferences.LABEL_SHADOW,
        DrawerPreferences.LABEL_SINGLE_LINE, DrawerPreferences.SHOW_FREQUENT_APPS,
        PopupMenuPreferences.UNINSTALL_HOME, PopupMenuPreferences.UNINSTALL_DRAWER,
        PopupMenuPreferences.STORE_HOME, PopupMenuPreferences.STORE_DRAWER, PopupMenuPreferences.HIDE_DRAWER,
    )
    private lateinit var original: Map<String, *>

    @Before
    fun setUp() {
        original = raw.all.filterKeys { it in keys }
        raw.edit().putBoolean("workspace_layout_locked", false).putBoolean("badge_popup_content", false)
            .putBoolean("gesture_hint_shown", true).remove(DrawerPreferences.HIDDEN_APPS).commit()
        DrawerPreferences(context).apply {
            layoutMode = DrawerLayoutMode.GRID
            tabBarPlacement = DrawerTabBarPlacement.NONE
            rememberPosition = false
        }
        PopupMenuPreferences(context).setActions(PopupActionVisibility(
            uninstallHome = true, uninstallDrawer = false, storeHome = true, storeDrawer = false, hideDrawer = false,
        ))
    }

    @After
    fun tearDown() {
        raw.edit().apply {
            keys.forEach(::remove)
            original.forEach { (key, value) ->
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is String -> putString(key, value)
                    is Int -> putInt(key, value)
                    is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                }
            }
        }.commit()
    }

    @Test
    fun hideDrawerActionWorksWhenPopupHasWindowFocus() {
        PopupMenuPreferences(context).setActions(PopupActionVisibility(
            uninstallHome = true, uninstallDrawer = false, storeHome = true, storeDrawer = false, hideDrawer = true,
        ))
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val actionProbe = PopupAppActions(context)
        val preferences = DrawerPreferences(context)
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false) }
            var selected: AppKey? = null
            assertTrue(until {
                home.onActivity { activity ->
                    selected = activity.findViewById<DrawerView>(R.id.drawer).visibleApps.firstOrNull {
                        it.key.userSerial == serial && actionProbe.target(it.key) != null
                    }?.key
                }
                selected != null
            })
            val key = requireNotNull(selected)
            openMenu(home, key)
            val hide = context.getString(R.string.menu_hide_drawer)
            assertTrue(until {
                var drawerHasFocus = true
                home.onActivity { drawerHasFocus = it.findViewById<DrawerView>(R.id.drawer).hasWindowFocus() }
                row(hide) != null && !drawerHasFocus
            })
            assertTrue(requireNotNull(row(hide)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { key in preferences.hiddenApps })
        }
    }

    @Test
    fun unrelatedCatalogueRefreshDismissesInvalidatedDrawerMenu() {
        PopupMenuPreferences(context).setActions(PopupActionVisibility(
            uninstallHome = true, uninstallDrawer = false, storeHome = true, storeDrawer = false, hideDrawer = true,
        ))
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val actionProbe = PopupAppActions(context)
        val preferences = DrawerPreferences(context)
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false) }
            var selected: AppKey? = null
            var unrelated: AppKey? = null
            assertTrue(until {
                home.onActivity { activity ->
                    val apps = activity.findViewById<DrawerView>(R.id.drawer).visibleApps
                    selected = apps.firstOrNull {
                        it.key.userSerial == serial && actionProbe.target(it.key) != null &&
                            apps.any { other -> other.key != it.key }
                    }?.key
                    unrelated = apps.firstOrNull { it.key != selected }?.key
                }
                selected != null && unrelated != null
            })
            val key = requireNotNull(selected)
            val otherKey = requireNotNull(unrelated)
            val hide = context.getString(R.string.menu_hide_drawer)
            openMenu(home, key, hide)
            val hideNode = requireNotNull(row(hide))
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val apps = drawer.visibleApps.map { app ->
                    if (app.key == otherKey) app.copy(label = app.label + " (updated)") else app
                }
                drawer.submitApps(apps, preferences.hiddenApps)
            }
            assertTrue(until { row(context.getString(R.string.menu_app_info)) == null })
            assertFalse(key in preferences.hiddenApps)
            hideNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            instrumentation.waitForIdleSync()
            assertFalse(key in preferences.hiddenApps)
        }
    }

    @Test
    fun drawerActionsHonorTheirColumnAndHideOnlyTheSelectedActivityAndProfile() {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val actionProbe = PopupAppActions(context)
        val preferences = DrawerPreferences(context)
        ActivityScenario.launch(HomeActivity::class.java).use { home ->
            home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false) }
            var selected: AppKey? = null
            var label = ""
            assertTrue(until {
                home.onActivity { activity ->
                    val app = activity.findViewById<DrawerView>(R.id.drawer).visibleApps.firstOrNull {
                        it.key.userSerial == serial && actionProbe.target(it.key) != null
                    }
                    if (app != null) { selected = app.key; label = app.label }
                }
                selected != null
            })
            val key = requireNotNull(selected)
            val otherActivity = key.copy(className = key.className + ".Other")
            val work = key.copy(userSerial = Long.MAX_VALUE)
            home.onActivity { preferences.hiddenApps = setOf(otherActivity, work) }
            assertTrue(until { visible(home, key) })
            openMenu(home, key)
            assertTrue(until { row(context.getString(R.string.menu_app_info)) != null })
            assertFalse(row(context.getString(R.string.menu_uninstall)) != null)
            assertFalse(row(context.getString(R.string.menu_play_store)) != null)
            assertFalse(row(context.getString(R.string.menu_hide_drawer)) != null)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { row(context.getString(R.string.menu_app_info)) == null })

            PopupMenuPreferences(context).setActions(PopupActionVisibility(
                uninstallHome = true, uninstallDrawer = false, storeHome = true, storeDrawer = false, hideDrawer = true,
            ))
            home.onActivity { raw.edit().putBoolean("workspace_layout_locked", true).commit() }
            openMenu(home, key)
            assertTrue(until { row(context.getString(R.string.menu_app_info)) != null })
            val hide = context.getString(R.string.menu_hide_drawer)
            assertFalse(row(hide) != null)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { row(context.getString(R.string.menu_app_info)) == null })
            home.onActivity { raw.edit().putBoolean("workspace_layout_locked", false).commit() }
            assertTrue(until { visible(home, key) })

            openMenu(home, key)
            assertTrue(until { row(hide) != null })
            PopupMenuPreferences(context).setActions(PopupActionVisibility(
                uninstallHome = true, uninstallDrawer = false, storeHome = true, storeDrawer = false, hideDrawer = false,
            ))
            assertTrue(until { row(context.getString(R.string.menu_app_info)) == null })
            assertFalse(key in preferences.hiddenApps)
            assertTrue(until {
                var ready = false
                home.onActivity { activity ->
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                    val adapter = list.adapter as? DrawerAppsAdapter ?: return@onActivity
                    val position = adapter.currentList.indexOfFirst { it is DrawerEntry.App && it.app.key == key }
                    ready = activity.hasWindowFocus() && drawer.hasWindowFocus() && drawer.isOpen &&
                        key.userSerial in drawer.eligibleProfileSerials && list.isShown &&
                        position >= 0 && list.findViewHolderForAdapterPosition(position)?.itemView?.isShown == true
                }
                ready
            })
            home.onActivity { activity ->
                // SharedPreferences delivers this background write's listeners after this main-thread block.
                val writer = Thread {
                    PopupMenuPreferences(context).setActions(PopupActionVisibility(
                        uninstallHome = true, uninstallDrawer = false, storeHome = true, storeDrawer = false, hideDrawer = true,
                    ))
                }
                writer.start()
                writer.join()
                val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                val adapter = list.adapter as DrawerAppsAdapter
                val position = adapter.currentList.indexOfFirst { it is DrawerEntry.App && it.app.key == key }
                assertTrue(requireNotNull(list.findViewHolderForAdapterPosition(position)?.itemView)
                    .performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
            }
            val hideShown = until { row(hide) != null }
            if (!hideShown) {
                var diagnostics = ""
                home.onActivity { activity ->
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                    diagnostics = "activityFocus=${activity.hasWindowFocus()}, drawerFocus=${drawer.hasWindowFocus()}, " +
                        "drawerOpen=${drawer.isOpen}, eligibleProfiles=${drawer.eligibleProfileSerials}, " +
                        "listShown=${list.isShown}, selectedVisible=${drawer.visibleApps.any { it.key == key }}, " +
                        "actions=${PopupMenuPreferences(context).actions()}, hidden=${key in preferences.hiddenApps}, " +
                        "targetValid=${actionProbe.target(key) != null}"
                }
                throw AssertionError("Hide row not shown: $diagnostics, " +
                    "appInfoVisible=${row(context.getString(R.string.menu_app_info)) != null}")
            }
            val staleHideNode = requireNotNull(row(hide))
            val originallyHidden = setOf(otherActivity, work)
            assertEquals(originallyHidden, preferences.hiddenApps)
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val epoch = drawer.drawerActionEpoch
                drawer.profileReceiver.onReceive(activity, Intent(Intent.ACTION_PROFILE_INACCESSIBLE)
                    .putExtra(Intent.EXTRA_USER, UserHandle.getUserHandleForUid(2_000_000_000)))
                assertTrue(serial in drawer.eligibleProfileSerials)
                assertTrue(drawer.eligibleProfileSerials.all { it == serial })
                assertTrue(drawer.drawerActionEpoch > epoch)
            }
            assertTrue(until { row(context.getString(R.string.menu_app_info)) == null })
            staleHideNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            instrumentation.waitForIdleSync()
            assertEquals(originallyHidden, preferences.hiddenApps)
            home.onActivity { activity ->
                activity.findViewById<DrawerView>(R.id.drawer).profileReceiver.onReceive(
                    activity, Intent(Intent.ACTION_PROFILE_ACCESSIBLE).putExtra(Intent.EXTRA_USER, UserHandle.getUserHandleForUid(2_000_000_000)),
                )
            }
            assertTrue(until { visible(home, key) })
            staleHideNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            instrumentation.waitForIdleSync()
            assertEquals(originallyHidden, preferences.hiddenApps)
            openMenu(home, key)
            assertTrue(until { row(hide) != null })
            assertTrue(requireNotNull(row(hide)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { key in preferences.hiddenApps && !visible(home, key) })
            assertEquals(originallyHidden + key, preferences.hiddenApps)

            home.onActivity { it.findViewById<EditText>(R.id.drawer_search).setText(label) }
            assertTrue("Hidden apps remain discoverable by search", until { visible(home, key) })
            home.onActivity { it.findViewById<EditText>(R.id.drawer_search).setText("") }
            assertTrue(until { !visible(home, key) })
            // The same preference is changed by App drawer settings when an app is unhidden.
            home.onActivity { preferences.hiddenApps = preferences.hiddenApps - key }
            assertTrue(until { visible(home, key) })
            assertTrue(otherActivity in preferences.hiddenApps && work in preferences.hiddenApps)
        }
    }

    @Test
    fun frequentPredictionDismissalSurvivesRecreationAndCanBeRestoredFromAppMenu() {
        val serial = context.getSystemService(UserManager::class.java).getSerialNumberForUser(Process.myUserHandle())
        val feedPreferences = context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE)
        val usageKeys = listOf("usage", "usage_sequence", "drawer_frequent_app_dismissed")
        val previousUsage = usageKeys.associateWith { feedPreferences.all[it] }
        try {
            feedPreferences.edit()
                .putString("usage", "[]")
                .putLong("usage_sequence", 0L)
                .putString("drawer_frequent_app_dismissed", "[]")
                .commit()
            ActivityScenario.launch(HomeActivity::class.java).use { home ->
                var target: AppKey? = null
                var accessibilityLabel = ""
                var label = ""
                home.onActivity { activity ->
                    DrawerPreferences(activity).showFrequentApps = true
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    drawer.open(showKeyboard = false)
                }
                assertTrue(until {
                    home.onActivity { activity ->
                        val app = activity.findViewById<DrawerView>(R.id.drawer).visibleApps.firstOrNull {
                            it.key.userSerial == serial && it.key.shortcutId == null && it.key.legacyId == null
                        }
                        if (app != null) {
                            target = app.key
                            accessibilityLabel = app.accessibilityLabel
                            label = app.label
                        }
                    }
                    target != null
                })
                val key = requireNotNull(target)
                FeedCards(feedPreferences).recordLaunch(key)
                home.onActivity {
                    val drawer = it.findViewById<DrawerView>(R.id.drawer)
                    drawer.close()
                    drawer.open(showKeyboard = false)
                }
                assertTrue(until {
                    var shown = false
                    home.onActivity { shown = it.findViewById<DrawerView>(R.id.drawer).isFrequentPrediction(key) }
                    shown
                })

                home.onActivity { activity ->
                    val row = activity.findViewById<LinearLayout>(R.id.drawer_predictions)
                    val tile = (0 until row.childCount).map(row::getChildAt)
                        .first { it.contentDescription?.toString() == accessibilityLabel }
                    assertTrue(tile.performLongClick())
                }
                val dismiss = context.getString(R.string.menu_dismiss_frequent_app)
                assertTrue(until { row(dismiss) != null })
                assertTrue(requireNotNull(row(dismiss)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until {
                    var dismissed = false
                    home.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        dismissed = drawer.isFrequentAppDismissed(key) && !drawer.isFrequentPrediction(key)
                    }
                    dismissed
                })
                assertTrue(visible(home, key))
                home.onActivity { activity ->
                    val search = activity.findViewById<EditText>(R.id.drawer_search)
                    search.setText(label)
                }
                assertTrue("Dismissal must not hide an app from search", until { visible(home, key) })
                home.onActivity { it.findViewById<EditText>(R.id.drawer_search).setText("") }
                home.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }

                home.recreate()
                home.onActivity { it.findViewById<DrawerView>(R.id.drawer).open(showKeyboard = false) }
                assertTrue(until {
                    var dismissed = false
                    home.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        dismissed = drawer.isFrequentAppDismissed(key) && !drawer.isFrequentPrediction(key)
                    }
                    dismissed
                })
                home.onActivity { DrawerPreferences(it).showFrequentApps = false }
                assertTrue(until {
                    var hidden = false
                    home.onActivity { hidden = !it.findViewById<DrawerView>(R.id.drawer).showFrequentApps }
                    hidden
                })
                home.onActivity { DrawerPreferences(it).showFrequentApps = true }
                assertTrue(until {
                    var restoredPreference = false
                    home.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        restoredPreference = drawer.showFrequentApps &&
                            drawer.isFrequentAppDismissed(key) && !drawer.isFrequentPrediction(key)
                    }
                    restoredPreference
                })

                val restore = context.getString(R.string.menu_restore_frequent_app)
                openMenu(home, key, restore)
                assertTrue(requireNotNull(row(restore)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertTrue(until {
                    var restored = false
                    home.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        restored = !drawer.isFrequentAppDismissed(key) && drawer.isFrequentPrediction(key)
                    }
                    restored
                })
            }
        } finally {
            feedPreferences.edit().apply {
                previousUsage.forEach { (name, value) ->
                    when (value) {
                        null -> remove(name)
                        is String -> putString(name, value)
                        is Long -> putLong(name, value)
                    }
                }
            }.commit()
        }
    }

    private fun visible(home: ActivityScenario<HomeActivity>, key: AppKey): Boolean {
        var result = false
        home.onActivity { result = it.findViewById<DrawerView>(R.id.drawer).visibleApps.any { app -> app.key == key } }
        return result
    }

    private fun openMenu(
        home: ActivityScenario<HomeActivity>,
        key: AppKey,
        requiredRow: String = context.getString(R.string.menu_app_info),
    ) {
        val appInfo = context.getString(R.string.menu_app_info)
        var nextAttempt = 0L
        assertTrue(until {
            if (row(requiredRow) != null) return@until true
            row(appInfo)?.let { appInfoRow ->
                var ancestor = appInfoRow.parent
                while (ancestor != null && !ancestor.isScrollable) ancestor = ancestor.parent
                ancestor?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                return@until row(requiredRow) != null
            }
            if (SystemClock.uptimeMillis() < nextAttempt) return@until false
            nextAttempt = SystemClock.uptimeMillis() + 200
            home.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                if (!activity.hasWindowFocus() || !drawer.hasWindowFocus() || !drawer.isOpen ||
                    key.userSerial !in drawer.eligibleProfileSerials || !list.isShown) return@onActivity
                val adapter = list.adapter as? DrawerAppsAdapter ?: return@onActivity
                val position = adapter.currentList.indexOfFirst { it is DrawerEntry.App && it.app.key == key }
                if (position < 0) return@onActivity
                val item = list.findViewHolderForAdapterPosition(position)?.itemView
                if (item == null) list.scrollToPosition(position)
                else if (item.isShown) item.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null)
            }
            row(requiredRow) != null
        })
    }

    private fun row(label: String): AccessibilityNodeInfo? {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        fun visit(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (node.isVisibleToUser && node.isClickable && node.text?.toString() == label) return node
            for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it)?.let { found -> return found } }
            return null
        }
        return automation.rootInActiveWindow?.let(::visit)
    }

    private fun until(condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
