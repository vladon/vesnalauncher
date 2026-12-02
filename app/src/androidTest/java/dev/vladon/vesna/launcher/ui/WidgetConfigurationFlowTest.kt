package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.ComponentActivity
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleCallback
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.ConfigurableWidgetFixtureProvider
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import dev.vladon.vesna.launcher.workspace.PendingWidgetPlacement
import dev.vladon.vesna.launcher.workspace.WidgetFixtureConfigureActivity
import dev.vladon.vesna.launcher.workspace.WidgetPlacementPhase
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WidgetConfigurationFlowTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val graph = VesnaApplication.graph(context)
    private val host = graph.widgetHostManager
    private val widgets = graph.database.widgetDao()
    private val pages = graph.database.workspacePageDao()
    private val preferences = WorkspacePreferences(context)
    private val provider = ComponentName(context, ConfigurableWidgetFixtureProvider::class.java)
    private val appWidgets = AppWidgetManager.getInstance(context)
    private val allocated = mutableSetOf<Int>()
    private var originalGrant: Boolean? = null
    private var originalLock: Boolean? = null
    private var originalPage: Long? = null
    private var pageId: Long? = null
    private var baselineIds = emptySet<Int>()
    private var baselineRows = emptySet<WidgetEntity>()
    private var userId = -1
    private lateinit var info: AppWidgetProviderInfo

    @Before
    fun setUp() = runBlocking {
        assertNull("Do not replace an existing widget placement", host.pending())
        userId = shell("am get-current-user").trim().toInt()
        assertEquals("Run the test in the foreground Android user", Process.myUid() / 100_000, userId)
        info = awaitNamed("fixture provider discovery") {
            var found: AppWidgetProviderInfo? = null
            while (found == null) {
                found = appWidgets.getInstalledProvidersForProfile(Process.myUserHandle())
                    .firstOrNull { it.provider == provider }
                if (found == null) delay(25)
            }
            requireNotNull(found)
        }
        assertEquals(ComponentName(context, WidgetFixtureConfigureActivity::class.java), info.configure)
        originalGrant = hasBindGrant()
        originalLock = preferences.layoutLocked
        originalPage = awaitNamed("capturing the initial workspace page") { graph.controller.state.first { it.pageIds.isNotEmpty() }.activePageId }
        preferences.layoutLocked = false
        pageId = graph.database.withTransaction {
            pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
        }
    }

    @After
    fun tearDown() = runBlocking<Unit> {
        try {
            instrumentation.runOnMainSync {
                val lifecycle = ActivityLifecycleMonitorRegistry.getInstance()
                listOf(Stage.RESUMED, Stage.PAUSED, Stage.STOPPED).flatMap {
                    lifecycle.getActivitiesInStage(it).filterIsInstance<WidgetFixtureConfigureActivity>()
                }.distinct().forEach { it.finish() }
            }
            instrumentation.waitForIdleSync()
            pageId?.let { page ->
                host.pending()?.takeIf { it.pageId == page && it.provider == provider }?.let {
                    allocated.add(it.appWidgetId)
                    host.cancel(it.token)
                }
                widgets.forPage(page).filter {
                    it.providerPackage == provider.packageName && it.providerClass == provider.className
                }.forEach {
                    widgets.deleteById(it.id)
                    host.release(it)
                }
                (allocated - baselineIds).forEach { id ->
                    if (id in host.host().appWidgetIds) host.host().deleteAppWidgetId(id)
                }
                originalPage?.let { previous ->
                    graph.controller.selectWorkspacePage(previous)
                    awaitNamed("restoring original page $previous") { graph.controller.state.first { it.activePageId == previous } }
                }
                pages.deleteIfEmpty(page)
            }
        } finally {
            originalLock?.let { preferences.layoutLocked = it }
            originalGrant?.let { setBindGrant(it) }
        }
    }

    @Test
    fun rejectingAndroidBindingDeletesTheAllocatedIdWithoutAddingARow() = runBlocking {
        setBindGrant(false)
        withHome { scenario ->
            val bindWindowId = placeWidgetAndAwaitBindDialog(scenario)
            val pending = awaitPending(WidgetPlacementPhase.BIND)
            assertEquals(requireNotNull(pageId), pending.pageId)
            assertTrue(pending.appWidgetId in host.host().appWidgetIds)
            assertNull(appWidgets.getAppWidgetInfo(pending.appWidgetId))
            assertEquals(baselineRows, widgets.all().toSet())
            respondToAndroidBinding(bindWindowId, allow = false)
            awaitCanceled(pending.appWidgetId)
            awaitNamed("Home regains focus after binding cancellation") {
                var focused = false
                while (!focused) {
                    scenario.onActivity { activity -> focused = activity.window.decorView.hasWindowFocus() }
                    if (!focused) delay(25)
                }
            }
            assertClean(pending.appWidgetId)
        }
    }

    @Test
    fun configurationCancellationAndRecreatedHomeIgnoreAnOldResultThenCommitOnce() = runBlocking {
        setBindGrant(false)
        withHome { scenario ->
            val bindWindowId = placeWidgetAndAwaitBindDialog(scenario)
            val binding = awaitPending(WidgetPlacementPhase.BIND)
            val bindRequestCode = requestCode(scenario, binding)
            assertNull(appWidgets.getAppWidgetInfo(binding.appWidgetId))
            respondToAndroidBinding(bindWindowId, allow = true)
            val canceled = awaitPending(WidgetPlacementPhase.CONFIGURE)
            assertEquals(binding.token, canceled.token)
            assertEquals(binding.appWidgetId, canceled.appWidgetId)
            val firstConfig = awaitConfiguration(canceled)
            val oldRequestCode = requestCode(scenario, canceled)
            assertNotEquals(bindRequestCode, oldRequestCode)
            sendLateResult(scenario, bindRequestCode, binding.appWidgetId)
            assertEquals(canceled, host.pending())
            assertEquals(baselineRows, widgets.all().toSet())
            clickConfiguration(firstConfig, android.R.id.button2)
            awaitCanceled(canceled.appWidgetId)
            assertClean(canceled.appWidgetId)

            setBindGrant(true)
            placeWidget(scenario)
            val current = awaitPending(WidgetPlacementPhase.CONFIGURE)
            val config = awaitConfiguration(current)
            assertNotEquals(canceled.token, current.token)
            assertNotEquals(canceled.appWidgetId, current.appWidgetId)
            assertNotEquals(oldRequestCode, requestCode(scenario, current))
            assertEquals(baselineRows, widgets.all().toSet())
            assertEquals(baselineIds + current.appWidgetId, host.host().appWidgetIds.toSet())

            sendLateResult(scenario, oldRequestCode, canceled.appWidgetId)
            assertEquals(current, host.pending())
            assertEquals(baselineRows, widgets.all().toSet())
            recreateWhileConfiguring(scenario)
            assertEquals("Recreation must preserve the original operation and rectangle", current, host.pending())
            assertEquals(baselineIds + current.appWidgetId, host.host().appWidgetIds.toSet())
            assertEquals(baselineRows, widgets.all().toSet())

            clickConfiguration(config, android.R.id.button1)
            awaitNamed("configuration commit for widget ${current.appWidgetId}") {
                while (host.pending() != null || widgets.forPage(requireNotNull(pageId)).isEmpty()) delay(25)
            }
            val row = widgets.forPage(requireNotNull(pageId)).single()
            assertEquals(current.appWidgetId, row.appWidgetId)
            assertEquals(current.providerPackage, row.providerPackage)
            assertEquals(current.providerClass, row.providerClass)
            assertEquals(current.pageId, row.pageId)
            assertEquals(current.cell, row.cellIndex)
            assertEquals(current.spanX, row.spanX)
            assertEquals(current.spanY, row.spanY)
            assertEquals(current.userSerial, row.userSerial)
            assertEquals(current.token, row.ownerToken)
            assertEquals(baselineRows + row, widgets.all().toSet())
            assertEquals(baselineIds + current.appWidgetId, host.host().appWidgetIds.toSet())
            assertNull(appWidgets.getAppWidgetInfo(canceled.appWidgetId))
            selectPage(scenario, current.pageId)
            awaitNamed("rendering committed widget ${current.appWidgetId}") {
                var rendered = false
                while (!rendered) {
                    scenario.onActivity { activity ->
                        val cell = activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(current.cell)
                        val widget = cell as? WidgetCellView
                        val view = widget?.getChildAt(0) as? AppWidgetHostView
                        rendered = view?.appWidgetId == current.appWidgetId
                    }
                    if (!rendered) delay(25)
                }
            }
        }
    }

    private suspend fun withHome(block: suspend (ActivityScenario<HomeActivity>) -> Unit) {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            awaitNamed("Home startup main-page selection") {
                // Fence Home's asynchronous startup selection before selecting the fixture page.
                withContext(Dispatchers.Main.immediate) { check(graph.controller.selectMainPage()) }
                val mainPage = graph.controller.mainPageId()
                graph.controller.state.first { it.activePageId == mainPage && mainPage in it.pageIds }
            }
            host.reconcile()
            selectPage(scenario, requireNotNull(pageId))
            baselineIds = host.host().appWidgetIds.toSet()
            baselineRows = widgets.all().toSet()
            block(scenario)
        }
    }

    private suspend fun selectPage(scenario: ActivityScenario<HomeActivity>, page: Long) {
        graph.controller.selectWorkspacePage(page)
        awaitNamed("controller selection of page $page") { graph.controller.state.first { it.activePageId == page } }
        val stateField = HomeActivity::class.java.getDeclaredField("renderedState").apply { isAccessible = true }
        awaitNamed("Home rendering page $page") {
            var ready = false
            while (!ready) {
                scenario.onActivity { activity ->
                    ready = (stateField.get(activity) as LauncherUiState).activePageId == page &&
                        activity.findViewById<View>(R.id.menu_anchor).isShown
                }
                if (!ready) delay(25)
            }
        }
    }

    private fun placeWidget(scenario: ActivityScenario<HomeActivity>) {
        // Start at the Home picker callback without depending on Compose catalog ordering.
        scenario.onActivity { activity ->
            HomeActivity::class.java.getDeclaredMethod(
                "placeWidget", AppWidgetProviderInfo::class.java, WidgetEntity::class.java,
            ).apply { isAccessible = true }.invoke(activity, info, null)
        }
    }

    private suspend fun placeWidgetAndAwaitBindDialog(scenario: ActivityScenario<HomeActivity>): Int? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            placeWidget(scenario)
            awaitNamed("modern bind-dialog foreground") {
                var ready = false
                while (!ready) {
                    val root = instrumentation.uiAutomation.rootInActiveWindow
                    try {
                        ready = root != null && root.packageName != null &&
                            root.packageName.toString() != context.packageName
                    } finally {
                        root?.recycle()
                    }
                    if (!ready) delay(25)
                }
            }
            return null
        }
        // Android 8–10 can crash when querying Home's unbound-provider accessibility tree.
        var homeWindowId = -1
        scenario.onActivity { activity ->
            val node = AccessibilityNodeInfo.obtain(activity.window.decorView)
            try {
                homeWindowId = node.windowId
            } finally {
                node.recycle()
            }
        }
        check(homeWindowId >= 0)
        val automation = instrumentation.uiAutomation
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = serviceInfo
            placeWidget(scenario)
            return awaitNamed("legacy Settings bind window for homeWindowId=$homeWindowId") {
                var dialogId: Int? = null
                while (dialogId == null) {
                    val focused = shell("dumpsys window windows").lineSequence().any {
                        "mCurrentFocus=" in it && "com.android.settings" in it &&
                            "AllowBindAppWidgetActivity" in it
                    }
                    if (focused) {
                        val windows = automation.windows
                        dialogId = try {
                            windows.firstOrNull {
                                it.id >= 0 && it.id != homeWindowId &&
                                    it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused
                            }?.id
                        } finally {
                            windows.forEach { it.recycle() }
                        }
                    }
                    if (dialogId == null) delay(25)
                }
                requireNotNull(dialogId)
            }
        } finally {
            val currentInfo = automation.serviceInfo
            currentInfo.flags = originalFlags
            automation.serviceInfo = currentInfo
        }
    }

    private suspend fun awaitPending(phase: WidgetPlacementPhase): PendingWidgetPlacement = awaitNamed("pending phase ${phase.name}") {
        var current = host.pending()
        while (current?.phase != phase) {
            delay(25)
            current = host.pending()
        }
        requireNotNull(current).also { allocated.add(it.appWidgetId) }
    }

    private suspend fun awaitCanceled(id: Int) = awaitNamed("cancellation of widget $id") {
        while (host.pending() != null || id in host.host().appWidgetIds) delay(25)
    }

    private suspend fun awaitConfiguration(pending: PendingWidgetPlacement): WidgetFixtureConfigureActivity {
        var config: WidgetFixtureConfigureActivity? = null
        awaitNamed("configuration activity for widget ${pending.appWidgetId}") {
            while (config == null) {
                instrumentation.runOnMainSync {
                    config = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                        .filterIsInstance<WidgetFixtureConfigureActivity>().singleOrNull()
                }
                if (config == null) delay(25)
            }
        }
        val activity = requireNotNull(config)
        assertEquals(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE, activity.intent.action)
        assertEquals(pending.appWidgetId, activity.intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID,
        ))
        assertEquals(provider, appWidgets.getAppWidgetInfo(pending.appWidgetId)?.provider)
        assertTrue(pending.appWidgetId in host.host().appWidgetIds)
        return activity
    }

    private suspend fun respondToAndroidBinding(windowId: Int?, allow: Boolean) {
        val action = if (allow) "allow" else "cancel"
        val buttonId = if (allow) "android:id/button1" else "android:id/button2"
        val automation = instrumentation.uiAutomation
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        try {
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            if (windowId != null) {
                serviceInfo.flags = serviceInfo.flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
            automation.serviceInfo = serviceInfo
            awaitNamed("clicking system bind $action windowId=$windowId") {
                var clicked = false
                while (!clicked) {
                    val windows = if (windowId != null) automation.windows else emptyList()
                    try {
                        // Android 8–10 can dereference an unbound provider when querying Home.
                        val root = if (windowId != null) {
                            windows.firstOrNull {
                                it.id == windowId && it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused
                            }?.root
                        } else {
                            automation.rootInActiveWindow
                        }
                        try {
                            val packageName = root?.packageName?.toString()
                            if (root != null && packageName != null &&
                                (if (windowId != null) packageName == "com.android.settings" else packageName != context.packageName)
                            ) {
                                val buttons = root.findAccessibilityNodeInfosByViewId(buttonId)
                                try {
                                    clicked = buttons.any { it.isClickable && it.performAction(AccessibilityNodeInfo.ACTION_CLICK) }
                                } finally {
                                    buttons.forEach { it.recycle() }
                                }
                            }
                        } finally {
                            root?.recycle()
                        }
                    } finally {
                        windows.forEach { it.recycle() }
                    }
                    if (!clicked) delay(25)
                }
            }
        } finally {
            val currentInfo = automation.serviceInfo
            currentInfo.flags = originalFlags
            automation.serviceInfo = currentInfo
        }
    }

    private fun clickConfiguration(activity: WidgetFixtureConfigureActivity, buttonId: Int) {
        instrumentation.runOnMainSync { assertTrue(activity.findViewById<View>(buttonId).performClick()) }
    }

    private fun sendLateResult(scenario: ActivityScenario<HomeActivity>, requestCode: Int, id: Int) {
        // Inject a late result through ComponentActivity's Android result entry point.
        scenario.onActivity { activity ->
            ComponentActivity::class.java.getDeclaredMethod(
                "onActivityResult", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Intent::class.java,
            ).apply { isAccessible = true }.invoke(
                activity, requestCode, Activity.RESULT_CANCELED,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
            )
        }
        instrumentation.waitForIdleSync()
    }

    private fun requestCode(scenario: ActivityScenario<HomeActivity>, pending: PendingWidgetPlacement): Int {
        var code: Int? = null
        scenario.onActivity { activity ->
            val saved = Bundle()
            activity.activityResultRegistry.onSaveInstanceState(saved)
            val keys = requireNotNull(saved.getStringArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_KEYS"))
            val codes = requireNotNull(saved.getIntegerArrayList("KEY_COMPONENT_ACTIVITY_REGISTERED_RCS"))
            val index = keys.indexOf("widget-${pending.token}-${pending.phase.name}")
            assertTrue("The actual configuration launch must be registered", index >= 0)
            code = codes[index]
        }
        return requireNotNull(code)
    }

    private suspend fun recreateWhileConfiguring(scenario: ActivityScenario<HomeActivity>) {
        val monitor = ActivityLifecycleMonitorRegistry.getInstance()
        val recreated = CountDownLatch(1)
        var original: HomeActivity? = null
        val callback = ActivityLifecycleCallback { activity, stage ->
            if (activity is HomeActivity && activity !== original && stage == Stage.CREATED) recreated.countDown()
        }
        instrumentation.runOnMainSync { monitor.addLifecycleCallback(callback) }
        try {
            // ActivityScenario.recreate() first foregrounds Home, closing the provider activity.
            scenario.onActivity { activity -> original = activity; activity.recreate() }
            if (!recreated.await(10, TimeUnit.SECONDS)) throw AssertionError(timeoutDiagnostics("Home recreation while configuration is open"))
            instrumentation.waitForIdleSync()
        } finally {
            instrumentation.runOnMainSync { monitor.removeLifecycleCallback(callback) }
        }
    }

    private suspend fun assertClean(id: Int) {
        assertFalse(id in host.host().appWidgetIds)
        assertNull(appWidgets.getAppWidgetInfo(id))
        assertEquals(baselineIds, host.host().appWidgetIds.toSet())
        assertEquals(baselineRows, widgets.all().toSet())
        assertTrue(widgets.forPage(requireNotNull(pageId)).isEmpty())
    }

    private suspend fun <T> awaitNamed(reason: String, block: suspend () -> T): T {
        try {
            return withTimeout(10_000) { block() }
        } catch (error: TimeoutCancellationException) {
            throw AssertionError(timeoutDiagnostics(reason), error)
        }
    }

    private suspend fun timeoutDiagnostics(reason: String): String {
        val details = mutableListOf("Timed out: $reason")
        fun capture(label: String, block: () -> Any?) {
            details.add("$label: " + try { block().toString() } catch (error: Exception) { "unavailable ($error)" })
        }
        capture("pending (phase/token/widget ID)") { host.pending() }
        capture("host IDs") { host.host().appWidgetIds.toList() }
        capture("allocated IDs") { allocated.toSet() }
        capture("fixture/original page IDs") { "$pageId / $originalPage" }
        capture("controller active/main/page IDs") {
            val state = graph.controller.state.value
            "${state.activePageId} / ${graph.controller.mainPageId()} / ${state.pageIds}"
        }
        capture("grid and workspace cell indices") {
            val state = graph.controller.state.value
            state.javaClass.declaredFields.filter {
                it.name.contains("grid", ignoreCase = true) || it.name.contains("cell", ignoreCase = true) ||
                    it.name.contains("workspace", ignoreCase = true)
            }.joinToString { field ->
                field.isAccessible = true
                "${field.name}=${field.get(state)}"
            }
        }
        capture("layoutLocked") { preferences.layoutLocked }
        capture("widgetSessionUnlocked") { graph.workspaceRepository.widgetSessionUnlocked }
        try {
            val rows = withTimeoutOrNull(1_000) { pageId?.let { widgets.forPage(it) }.toString() }
            details.add("fixture-page widget rows: ${rows ?: "unavailable (timed out)"}")
        } catch (error: Exception) {
            details.add("fixture-page widget rows: unavailable ($error)")
        }
        capture("window focus") {
            shell("dumpsys window windows").lineSequence()
                .filter { "mCurrentFocus=" in it || "mFocusedApp=" in it }.joinToString("\n")
        }
        capture("resumed activities") {
            shell("dumpsys activity activities").lineSequence()
                .filter { "mResumedActivity" in it || "topResumedActivity" in it }.joinToString("\n")
        }
        return details.joinToString("\n")
    }

    private fun shell(command: String): String = ParcelFileDescriptor.AutoCloseInputStream(
        instrumentation.uiAutomation.executeShellCommand(command),
    ).bufferedReader().use { it.readText() }

    private fun hasBindGrant(): Boolean {
        val dump = shell("dumpsys appwidget")
        check("Grants:" in dump) { "Cannot read appwidget bind grants" }
        return Regex("(?m)^\\s*\\[\\d+]\\s+user=$userId\\s+package=${Regex.escape(context.packageName)}\\s*$")
            .containsMatchIn(dump.substringAfter("Grants:"))
    }

    private fun setBindGrant(granted: Boolean) {
        val action = if (granted) "grantbind" else "revokebind"
        val output = shell("appwidget $action --package ${context.packageName} --user $userId")
        assertEquals("Unable to set widget bind grant: $output", granted, hasBindGrant())
    }
}
