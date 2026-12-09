package dev.vladon.vesna.launcher.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import java.util.Locale
import java.util.UUID
import kotlin.math.ceil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchProviderUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val automation get() = instrumentation.uiAutomation
    private val prefix = "provider-ui-${UUID.randomUUID()}"
    private var registry = SaveableStateRegistry(null) { true }
    private val isolated = object : ContextWrapper(context) {
        override fun getSharedPreferences(name: String, mode: Int) =
            baseContext.getSharedPreferences("$prefix-$name", mode)
    }
    private val store get() = SearchProviderPreferences(isolated)

    @After
    fun cleanup() {
        context.deleteSharedPreferences("$prefix-vesna_launcher")
        context.deleteSharedPreferences("$prefix-vesna_search_providers")
    }

    @Test
    fun searchSettingsEntryOpensAndReturnsToSearch() {
        launch(searchRoot = true).use {
            val entry = awaitNode { it.isClickable && it.hasLabel(text(R.string.search_provider_settings)) }
            assertTouchTarget(entry)
            assertTrue(entry.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertNotNull(awaitNode(text(R.string.search_provider_add)) { it.isClickable && it.contentDescription?.toString() == text(R.string.search_provider_add) })
            clickDescription(text(R.string.search_provider_back))
            assertNotNull(awaitNode { it.isClickable && it.hasLabel(text(R.string.search_provider_settings)) })
        }
    }

    @Test
    fun rtlAccessibleEnableAndReorderSurviveRecreation() {
        launch().use { scenario ->
            val label = text(R.string.search_provider_maps)
            val checkbox = awaitNode { it.isCheckable && it.contentDescription?.toString() == label }
            val handle = awaitNode { it.contentDescription?.toString() == context.getString(R.string.search_provider_move_handle, label) }
            assertTouchTarget(checkbox)
            assertTouchTarget(handle)
            assertTrue(checkbox.isChecked)
            val checkBounds = Rect().also(checkbox::getBoundsInScreen)
            val handleBounds = Rect().also(handle::getBoundsInScreen)
            assertTrue("RTL must place the reorder handle before the checkbox", handleBounds.centerX() < checkBounds.centerX())
            assertTrue(checkbox.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { store.load().first { it.id == "maps" }.enabled.not() })
            val refreshedHandle = awaitNode { it.contentDescription?.toString() == context.getString(R.string.search_provider_move_handle, label) }
            val moveUp = text(R.string.drawer_groups_move_up)
            val action = requireNotNull(refreshedHandle.actionList.firstOrNull { it.label?.toString() == moveUp })
            assertTrue(refreshedHandle.performAction(action.id))
            assertTrue(until { store.load().map { it.id } == listOf("web", "store", "maps", "wikipedia", "videos", "google_web", "duckduckgo", "youtube_music") })
            recreate(scenario)
            val restored = awaitNode { it.isCheckable && it.contentDescription?.toString() == label }
            assertFalse(restored.isChecked)
            assertEquals(listOf("web", "store", "maps", "wikipedia", "videos", "google_web", "duckduckgo", "youtube_music"), store.load().map { it.id })
        }
    }

    @Test
    fun customEditorValidatesCancelsRestoresDraftAndEditsOrRemoves() {
        launch().use { scenario ->
            openAdd()
            setField(1, "Books")
            setField(0, "intent://vesna-search.invalid/?q=%s")
            assertNotNull(awaitNode { it.hasLabel(text(R.string.search_provider_invalid_url)) })
            assertTrue(until { !button(text(R.string.drawer_groups_ok)).isEnabled })
            val originalUrl = "https://vesna-search.invalid/first?q=%s"
            setField(0, originalUrl)
            assertTrue(until { button(text(R.string.drawer_groups_ok)).isEnabled })
            recreate(scenario)
            assertTrue(until { fields().size == 2 && fields()[0].text?.toString() == originalUrl && fields()[1].text?.toString() == "Books" })
            clickButton(text(R.string.drawer_groups_cancel))
            assertTrue(until { fields().isEmpty() })
            assertTrue(store.load().none { it.isCustom })

            openAdd()
            setField(0, originalUrl)
            setField(1, "Books")
            clickButton(text(R.string.drawer_groups_ok))
            assertTrue(until { store.load().any { it.name == "Books" } })
            val created = store.load().single { it.name == "Books" }
            clickNamedProvider("Books")
            setField(0, "https://user@vesna-search.invalid/?q=%s")
            assertTrue(until { !button(text(R.string.drawer_groups_ok)).isEnabled })
            clickButton(text(R.string.drawer_groups_cancel))
            assertEquals(created, store.load().single { it.id == created.id })

            clickNamedProvider("Books")
            val editedUrl = "https://vesna-search.invalid/second?q=%s"
            setField(0, editedUrl)
            setField(1, "Reading")
            clickButton(text(R.string.drawer_groups_ok))
            assertTrue(until { store.load().any { it.id == created.id && it.name == "Reading" && it.template == editedUrl } })
            openAdd()
            setField(0, "https://vesna-search.invalid/other?q=%s")
            setField(1, "reading")
            assertNotNull(awaitNode { it.hasLabel(text(R.string.search_provider_duplicate)) })
            assertTrue(until { !button(text(R.string.drawer_groups_ok)).isEnabled })
            setField(1, "Another engine")
            setField(0, editedUrl)
            assertNotNull(awaitNode { it.hasLabel(text(R.string.search_provider_duplicate)) })
            assertTrue(until { !button(text(R.string.drawer_groups_ok)).isEnabled })
            clickButton(text(R.string.drawer_groups_cancel))

            openOptions("Reading")
            clickButton(text(R.string.drawer_groups_delete))
            clickButton(text(R.string.drawer_groups_cancel))
            assertTrue(store.load().any { it.id == created.id })
            openOptions("Reading")
            clickButton(text(R.string.drawer_groups_delete))
            clickButton(text(R.string.drawer_groups_delete))
            assertTrue(until { store.load().none { it.id == created.id } })
        }
    }

    @Test
    fun legacyCustomProviderCanKeepNameMatchingNewBuiltin() {
        val custom = SearchProviderSetting(SearchProviderPreferences.newId(), enabled = false, name = "Wikipedia", template = "https://vesna-search.invalid/old?q=%s")
        store.save(defaultSearchProviders + custom)
        launch().use {
            clickNamedProvider("Wikipedia")
            val newUrl = "https://vesna-search.invalid/new?q=%s"
            setField(0, newUrl)
            clickButton(text(R.string.drawer_groups_ok))
            assertTrue(until { store.load().single { it.id == custom.id } == custom.copy(template = newUrl) })
        }
    }

    @Test
    fun duckDuckGoInfoAndSelectionRemainAccessible() {
        launch().use { scenario ->
            val label = text(R.string.search_provider_duckduckgo)
            clickDescription(context.getString(R.string.search_provider_info, label))
            assertNotNull(awaitNode { it.hasLabel(text(R.string.search_provider_duckduckgo_info)) })
            clickButton(text(R.string.drawer_groups_ok))
            val checkbox = awaitNode { it.isCheckable && it.contentDescription?.toString() == label }
            assertFalse(checkbox.isChecked)
            assertTrue(checkbox.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            recreate(scenario)
            val restored = awaitNode { it.isCheckable && it.contentDescription?.toString() == label }
            assertTrue(restored.isChecked)
        }
    }

    @Test
    fun localeChangeUpdatesDuplicateValidationAndAccessibleActions() {
        fun localized(language: String): Context {
            val configuration = Configuration(context.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
            return context.createConfigurationContext(configuration)
        }
        val english = localized("en")
        val russian = localized("ru")
        var current = english
        val configuration = mutableStateOf(Configuration(english.resources.configuration))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    override fun getResources() = current.resources
                    override fun getSharedPreferences(name: String, mode: Int) =
                        context.getSharedPreferences("$prefix-$name", mode)
                }
                activity.setContent {
                    CompositionLocalProvider(
                        LocalContext provides isolated,
                        LocalConfiguration provides configuration.value,
                        LocalSaveableStateRegistry provides registry,
                    ) {
                        VesnaTheme(dark = false) { SearchProvidersScreen(onBack = {}) }
                    }
                }
            }
            fun handle(localized: Context): AccessibilityNodeInfo {
                val label = localized.getString(R.string.search_provider_maps)
                val description = localized.getString(R.string.search_provider_move_handle, label)
                return awaitNode(description) { it.contentDescription?.toString() == description }
            }
            fun assertOptionsAction(node: AccessibilityNodeInfo, localized: Context) {
                val label = localized.getString(R.string.search_provider_maps)
                val actionLabel = localized.getString(R.string.search_provider_options, label)
                assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK && it.label?.toString() == actionLabel })
            }
            assertOptionsAction(handle(english), english)
            clickDescription(english.getString(R.string.search_provider_add))
            setField(0, "https://vesna-search.invalid/?q=%s")
            setField(1, russian.getString(R.string.search_provider_maps))
            assertTrue(until { button(english.getString(R.string.drawer_groups_ok)).isEnabled })
            scenario.onActivity {
                current = russian
                configuration.value = Configuration(russian.resources.configuration)
            }
            val duplicate = russian.getString(R.string.search_provider_duplicate)
            assertNotNull(awaitNode(duplicate) { it.hasLabel(duplicate) })
            assertTrue(until { !button(russian.getString(R.string.drawer_groups_ok)).isEnabled })
            val russianTitle = russian.getString(R.string.search_provider_add)
            val russianHelp = russian.getString(R.string.search_provider_url_help)
            assertNotNull(awaitNode(russianTitle) { it.hasLabel(russianTitle) })
            assertNotNull(awaitNode(russianHelp) { it.hasLabel(russianHelp) })
            assertTrue(until {
                val currentFields = fields()
                currentFields.size == 2 &&
                    currentFields[0].text?.toString() == "https://vesna-search.invalid/?q=%s" &&
                    currentFields[1].text?.toString() == russian.getString(R.string.search_provider_maps)
            })
            scenario.onActivity {
                current = english
                configuration.value = Configuration(english.resources.configuration)
            }
            val englishTitle = english.getString(R.string.search_provider_add)
            val englishHelp = english.getString(R.string.search_provider_url_help)
            assertNotNull(awaitNode(englishTitle) { it.hasLabel(englishTitle) })
            assertNotNull(awaitNode(englishHelp) { it.hasLabel(englishHelp) })
            assertTrue(until { button(english.getString(R.string.drawer_groups_ok)).isEnabled })
            scenario.onActivity {
                current = russian
                configuration.value = Configuration(russian.resources.configuration)
            }
            assertNotNull(awaitNode(duplicate) { it.hasLabel(duplicate) })
            assertTrue(until { !button(russian.getString(R.string.drawer_groups_ok)).isEnabled })
            clickButton(russian.getString(R.string.drawer_groups_cancel))
            assertOptionsAction(handle(russian), russian)
        }
    }

    @Test
    fun builtInProviderIconRefreshesOnConfigurationChange() {
        var iconColor = Color.RED
        val resources = object : Resources(context.assets, context.resources.displayMetrics, context.resources.configuration) {
            override fun getDrawable(id: Int, theme: Theme?): Drawable =
                if (id == R.drawable.ic_search_provider_google) ColorDrawable(iconColor) else super.getDrawable(id, theme)
        }
        val configuration = mutableStateOf(Configuration(context.resources.configuration))
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val isolated = object : ContextWrapper(activity) {
                    override fun getResources() = resources
                    override fun getSharedPreferences(name: String, mode: Int) =
                        context.getSharedPreferences("$prefix-$name", mode)
                }
                activity.setContent {
                    CompositionLocalProvider(LocalContext provides isolated, LocalConfiguration provides configuration.value) {
                        VesnaTheme(dark = false) { SearchProvidersScreen(onBack = {}) }
                    }
                }
            }
            fun hasIcon(view: View, color: Int): Boolean =
                (view is ImageView && (view.drawable as? ColorDrawable)?.color == color) ||
                    (view is ViewGroup && (0 until view.childCount).any { hasIcon(view.getChildAt(it), color) })
            fun iconVisible(color: Int): Boolean {
                var found = false
                scenario.onActivity { found = hasIcon(it.window.decorView, color) }
                return found
            }
            assertTrue(until { iconVisible(Color.RED) })
            scenario.onActivity {
                iconColor = Color.BLUE
                configuration.value = Configuration(configuration.value).apply { fontScale += .1f }
            }
            assertTrue(until { iconVisible(Color.BLUE) })
        }
    }

    private fun launch(searchRoot: Boolean = false): ActivityScenario<SettingsActivity> {
        val scenario = ActivityScenario.launch(SettingsActivity::class.java)
        try {
            install(scenario, searchRoot)
            return scenario
        } catch (error: Throwable) {
            try {
                scenario.close()
            } catch (closeError: Throwable) {
                error.addSuppressed(closeError)
            }
            throw error
        }
    }

    private fun install(scenario: ActivityScenario<SettingsActivity>, searchRoot: Boolean = false) {
        scenario.onActivity { activity ->
            val isolated = object : ContextWrapper(activity) {
                override fun getSharedPreferences(name: String, mode: Int) =
                    context.getSharedPreferences("$prefix-$name", mode)
            }
            activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalContext provides isolated,
                    LocalSaveableStateRegistry provides registry,
                    LocalLayoutDirection provides LayoutDirection.Rtl,
                    LocalDensity provides Density(density.density, 1.5f),
                ) {
                    VesnaTheme(dark = false) {
                        if (searchRoot) {
                            SearchSettingsScreen(onBack = {}, searchTarget = R.string.search_provider_settings)
                        } else {
                            SearchProvidersScreen(onBack = {})
                        }
                    }
                }
            }
        }
    }

    private fun recreate(scenario: ActivityScenario<SettingsActivity>) {
        var saved: Map<String, List<Any?>> = emptyMap()
        scenario.onActivity { saved = registry.performSave() }
        scenario.recreate()
        registry = SaveableStateRegistry(saved) { true }
        install(scenario)
    }

    private fun openAdd() = clickDescription(text(R.string.search_provider_add))
    private fun openOptions(name: String) = clickDescription(context.getString(R.string.search_provider_move_handle, name))
    private fun clickNamedProvider(name: String) {
        val node = awaitNode { it.isClickable && !it.isCheckable && it.hasLabel(name) }
        assertTouchTarget(node)
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }
    private fun clickDescription(description: String) {
        val node = awaitNode(description) { it.isClickable && it.contentDescription?.toString() == description }
        assertTouchTarget(node)
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }
    private fun button(label: String): AccessibilityNodeInfo = awaitNode(label) {
        it.hasLabel(label) && (it.isClickable || (!it.isEnabled && it.className?.toString() == "android.widget.Button"))
    }
    private fun clickButton(label: String) {
        val node = button(label)
        assertTrue("$label is disabled", node.isEnabled)
        assertTrue(node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }
    private fun fields(): List<AccessibilityNodeInfo> = nodes { it.isEditable }.sortedBy {
        Rect().also(it::getBoundsInScreen).top
    }
    private fun setField(index: Int, value: String) {
        assertTrue(until { fields().size == 2 })
        val arguments = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
        assertTrue(fields()[index].performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
        assertTrue(until { fields().getOrNull(index)?.text?.toString() == value })
    }
    private fun AccessibilityNodeInfo.hasLabel(label: String): Boolean {
        if (text?.toString() == label || contentDescription?.toString() == label) return true
        for (index in 0 until childCount) if (getChild(index)?.hasLabel(label) == true) return true
        return false
    }
    private fun nodes(predicate: (AccessibilityNodeInfo) -> Boolean): List<AccessibilityNodeInfo> {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val root = automation.rootInActiveWindow ?: return emptyList()
        fun collect(node: AccessibilityNodeInfo): List<AccessibilityNodeInfo> {
            val found = if (node.isVisibleToUser && predicate(node)) listOf(node) else emptyList()
            return found + (0 until node.childCount).mapNotNull(node::getChild).flatMap(::collect)
        }
        return collect(root)
    }
    private fun awaitNode(description: String = "matching predicate", predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 5_000
        var direction = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        do {
            nodes(predicate).firstOrNull()?.let { return it }
            val scrollers = nodes { it.isScrollable }
            if (scrollers.asReversed().none { it.performAction(direction) }) {
                direction = if (direction == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) {
                    AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                } else {
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                }
            }
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError("Accessibility target not found: $description\n${accessibilityTree()}")
    }
    private fun accessibilityTree(): String {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val root = automation.rootInActiveWindow ?: return "No active accessibility root"
        val dump = StringBuilder("Accessibility tree (up to 100 nodes):\n")
        var count = 0
        fun appendNode(node: AccessibilityNodeInfo, depth: Int) {
            if (count >= 100) return
            count++
            val bounds = Rect().also(node::getBoundsInScreen)
            dump.append("  ".repeat(depth))
                .append("class=").append(node.className)
                .append(" text=").append(node.text)
                .append(" contentDescription=").append(node.contentDescription)
                .append(" clickable=").append(node.isClickable)
                .append(" enabled=").append(node.isEnabled)
                .append(" visible=").append(node.isVisibleToUser)
                .append(" bounds=").append(bounds).append('\n')
            for (index in 0 until node.childCount) {
                if (count >= 100) break
                node.getChild(index)?.let { appendNode(it, depth + 1) }
            }
        }
        appendNode(root, 0)
        if (count == 100) dump.append("(node limit reached)\n")
        return dump.toString()
    }
    private fun assertTouchTarget(node: AccessibilityNodeInfo) {
        val bounds = Rect().also(node::getBoundsInScreen)
        val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
        assertTrue("Touch target is too narrow: $bounds", bounds.width() >= minimum)
        assertTrue("Touch target is too short: $bounds", bounds.height() >= minimum)
    }
    private fun text(id: Int) = context.getString(id)
    private fun until(predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (predicate()) return true
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
