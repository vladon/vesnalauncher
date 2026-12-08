package dev.vladon.vesna.launcher.settings

import android.app.WallpaperManager
import android.content.Context
import android.content.ContextWrapper
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.Window
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.annotation.StringRes
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchSettingsScreenTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val automation get() = instrumentation.uiAutomation
    private val backCount = AtomicInteger()
    private lateinit var fixtureName: String
    private lateinit var fixtureContext: Context
    private lateinit var preferences: LauncherSearchPreferences
    private lateinit var activeScenario: ActivityScenario<SettingsActivity>

    @Before
    fun setUp() {
        fixtureName = "search-settings-${UUID.randomUUID()}"
        val base = context
        fixtureContext = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) =
                base.getSharedPreferences(if (name == "vesna_launcher") fixtureName else name, mode)
        }
        preferences = LauncherSearchPreferences(fixtureContext).apply {
            mode = LauncherSearchMode.IMMERSIVE
            limitAppsToOneRow = true
            microresultsEnabled = true
            shortcutsEnabled = true
            foldersEnabled = false
            privateKeyboard = true
        }
    }

    @After
    fun tearDown() {
        context.deleteSharedPreferences(fixtureName)
    }

    @Test
    fun selectionsAndTogglesPersistAcrossActivityRecreation() {
        launch().use { scenario ->
            assertPreview(LauncherSearchMode.IMMERSIVE, true)
            selectMode(LauncherSearchMode.WINDOW)
            assertEquals(LauncherSearchMode.WINDOW, preferences.mode)
            assertPreview(LauncherSearchMode.WINDOW, true)
            toggle(R.string.search_settings_limit_apps)
            toggle(R.string.search_settings_folders)
            toggle(R.string.search_settings_microresults)
            toggle(R.string.search_settings_shortcuts)
            toggle(R.string.search_settings_private_keyboard)
            assertFalse(preferences.limitAppsToOneRow)
            assertTrue(preferences.foldersEnabled)
            assertFalse(preferences.microresultsEnabled)
            assertFalse(preferences.shortcutsEnabled)
            assertFalse(preferences.privateKeyboard)
            assertPreview(LauncherSearchMode.WINDOW, false)

            scenario.recreate()
            install(scenario)
            assertPreview(LauncherSearchMode.WINDOW, false)
            assertChecked(R.string.search_settings_limit_apps, false)
            assertChecked(R.string.search_settings_folders, true)
            assertChecked(R.string.search_settings_microresults, false)
            assertChecked(R.string.search_settings_shortcuts, false)
            assertChecked(R.string.search_settings_private_keyboard, false)
            selectMode(LauncherSearchMode.IMMERSIVE)
            assertEquals(LauncherSearchMode.IMMERSIVE, preferences.mode)
            toggle(R.string.search_settings_limit_apps)
            toggle(R.string.search_settings_folders)
            toggle(R.string.search_settings_microresults)
            toggle(R.string.search_settings_shortcuts)
            toggle(R.string.search_settings_private_keyboard)
            assertTrue(preferences.limitAppsToOneRow)
            assertFalse(preferences.foldersEnabled)
            assertTrue(preferences.microresultsEnabled)
            assertTrue(preferences.shortcutsEnabled)
            assertTrue(preferences.privateKeyboard)
            assertPreview(LauncherSearchMode.IMMERSIVE, true)
        }
    }

    @Test
    fun selectingCurrentModeDismissesMenuByAccessibility() {
        launch().use {
            selectMode(LauncherSearchMode.IMMERSIVE)
            assertPreview(LauncherSearchMode.IMMERSIVE, true)
            selectMode(LauncherSearchMode.WINDOW)
            selectMode(LauncherSearchMode.WINDOW)
            assertPreview(LauncherSearchMode.WINDOW, true)
        }
    }

    @Test
    fun resumeReloadsChangesMadeOutsideTheScreen() {
        launch().use { scenario ->
            assertPreview(LauncherSearchMode.IMMERSIVE, true)
            scenario.moveToState(Lifecycle.State.CREATED)
            preferences.mode = LauncherSearchMode.WINDOW
            preferences.limitAppsToOneRow = false
            preferences.foldersEnabled = true
            preferences.microresultsEnabled = false
            preferences.shortcutsEnabled = false
            preferences.privateKeyboard = false
            scenario.moveToState(Lifecycle.State.RESUMED)
            assertPreview(LauncherSearchMode.WINDOW, false)
            assertChecked(R.string.search_settings_limit_apps, false)
            assertChecked(R.string.search_settings_folders, true)
            assertChecked(R.string.search_settings_microresults, false)
            assertChecked(R.string.search_settings_shortcuts, false)
            assertChecked(R.string.search_settings_private_keyboard, false)
        }
    }

    @Test
    fun backButtonAndSystemBackUseTheSameCallback() {
        launch().use {
            val back = context.getString(R.string.settings_back_to_root)
            assertTrue(until { labelledActionable(back) != null })
            val button = requireNotNull(labelledActionable(back))
            assertEquals("android.widget.Button", button.className?.toString())
            assertTouchTarget(button)
            assertNoClickableDescendants(button)
            assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertTrue(until { backCount.get() == 1 })
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            assertTrue(until { backCount.get() == 2 })
        }
    }

    @Test
    fun rtlAndLargeTextCanReachAndChangeEverySetting() {
        launch(rtl = true, largeText = true).use {
            val modeButton = modeControl()
            assertTouchTarget(modeButton)
            selectMode(LauncherSearchMode.IMMERSIVE)
            selectMode(LauncherSearchMode.WINDOW)
            assertPreview(LauncherSearchMode.WINDOW, true)
            for (title in listOf(R.string.search_settings_limit_apps, R.string.search_settings_microresults, R.string.search_settings_shortcuts, R.string.search_settings_private_keyboard)) {
                val node = checkable(title)
                val label = context.getString(title)
                assertTouchTarget(node)
                assertTrue(label, node.isChecked)
                assertTrue(label, node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertChecked(title, false)
            }
            val folders = checkable(R.string.search_settings_folders)
            assertTouchTarget(folders)
            assertFalse(folders.isChecked)
            assertTrue(folders.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertChecked(R.string.search_settings_folders, true)
        }
    }

    @Test
    fun settingsSearchTargetRevealsTheRequestedRow() {
        launch(target = R.string.search_settings_private_keyboard).use {
            val title = context.getString(R.string.search_settings_private_keyboard)
            assertTrue(until { labelledActionable(title, checkable = true) != null })
            assertTrue(until { find { it.text?.toString() == context.getString(R.string.settings_search_match) } != null })
        }
    }

    @Test
    fun wallpaperWindowIsScopedAcrossDisposalAndRecreation() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            activeScenario = scenario
            lateinit var oldWindow: Window
            lateinit var original: WindowState
            var canComposite = false
            scenario.onActivity { activity ->
                oldWindow = activity.window
                original = windowState(oldWindow)
                canComposite = Build.VERSION.SDK_INT >= 34 &&
                    WallpaperManager.getInstance(activity).isWallpaperSupported
            }
            install(scenario)
            assertPreview(LauncherSearchMode.IMMERSIVE, true)
            assertWallpaperWindow(scenario, oldWindow, original, canComposite)
            selectMode(LauncherSearchMode.WINDOW)
            assertPreview(LauncherSearchMode.WINDOW, true)
            assertWallpaperWindow(scenario, oldWindow, original, canComposite)

            scenario.onActivity { it.setContent { } }
            assertTrue(until {
                var restored = false
                scenario.onActivity { restored = windowState(oldWindow).sameAs(original) }
                restored
            })
            install(scenario)
            assertPreview(LauncherSearchMode.WINDOW, true)
            assertWallpaperWindow(scenario, oldWindow, original, canComposite)
            val destroyedWindowState = scenario.recreateAndCaptureOnDestroy { windowState(it.window) }
            assertTrue(
                "Destroyed wallpaper window was not restored: destroyed=$destroyedWindowState, original=$original",
                destroyedWindowState.sameAs(original),
            )

            lateinit var newWindow: Window
            lateinit var newOriginal: WindowState
            var newCanComposite = false
            scenario.onActivity { activity ->
                newWindow = activity.window
                newOriginal = windowState(newWindow)
                newCanComposite = Build.VERSION.SDK_INT >= 34 &&
                    WallpaperManager.getInstance(activity).isWallpaperSupported
            }
            install(scenario)
            assertPreview(LauncherSearchMode.WINDOW, true)
            assertWallpaperWindow(scenario, newWindow, newOriginal, newCanComposite)
            scenario.onActivity { it.setContent { } }
            assertTrue("Recreated wallpaper window was not restored", until {
                var restored = false
                scenario.onActivity { restored = windowState(newWindow).sameAs(newOriginal) }
                restored
            })
        }
    }

    private data class BackgroundState(
        val drawable: Drawable,
        val alpha: Int,
        val color: Int?,
        val insets: Rect?,
        val child: BackgroundState?,
    )

    private data class WindowState(
        val flags: Int,
        val format: Int,
        val background: BackgroundState?,
        val touches: Boolean?,
    )

    private fun backgroundState(drawable: Drawable?): BackgroundState? {
        drawable ?: return null
        val inset = drawable as? InsetDrawable
        return BackgroundState(
            drawable,
            drawable.alpha,
            (drawable as? ColorDrawable)?.color,
            inset?.let { wrapper -> Rect().also { wrapper.getPadding(it) } },
            inset?.drawable?.let(::backgroundState),
        )
    }

    private fun BackgroundState?.sameBackground(other: BackgroundState?, compareAppearance: Boolean): Boolean {
        if (this == null || other == null) return this == null && other == null
        return drawable === other.drawable && insets == other.insets &&
            (!compareAppearance || (alpha == other.alpha && color == other.color)) &&
            child.sameBackground(other.child, compareAppearance)
    }

    private fun BackgroundState?.leaf(): BackgroundState? {
        var current = this
        while (current?.child != null) current = current.child
        return current
    }

    private fun WindowState.sameAs(other: WindowState): Boolean =
        flags == other.flags && format == other.format && touches == other.touches &&
            background.sameBackground(other.background, compareAppearance = true)

    private fun windowState(window: Window) = WindowState(
        window.attributes.flags,
        window.attributes.format,
        backgroundState(window.decorView.background),
        if (Build.VERSION.SDK_INT >= 34) window.attributes.areWallpaperTouchEventsEnabled() else null,
    )

    private fun assertWallpaperWindow(
        scenario: ActivityScenario<SettingsActivity>,
        window: Window,
        original: WindowState,
        canComposite: Boolean,
    ) {
        assertTrue("Wallpaper window did not reach the expected state", until {
            var matches = false
            scenario.onActivity { activity ->
                val state = windowState(window)
                val originalLeaf = original.background.leaf()
                val leaf = state.background.leaf()
                matches = if (canComposite) {
                    state.flags == (original.flags or WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) &&
                        state.touches == false &&
                        state.format == PixelFormat.TRANSLUCENT &&
                        state.background.sameBackground(original.background, compareAppearance = false) &&
                        originalLeaf != null &&
                        originalLeaf.drawable is ColorDrawable &&
                        originalLeaf.drawable === activity.wallpaperPreviewBackground &&
                        originalLeaf.alpha == 255 &&
                        leaf != null && leaf.drawable is ColorDrawable && leaf.alpha == 0
                } else {
                    state.sameAs(original)
                }
            }
            matches
        })
    }

    private fun launch(rtl: Boolean = false, largeText: Boolean = false, target: Int? = null): ActivityScenario<SettingsActivity> =
        ActivityScenario.launch(SettingsActivity::class.java).also {
            activeScenario = it
            install(it, rtl, largeText, target)
        }

    private fun install(scenario: ActivityScenario<SettingsActivity>, rtl: Boolean = false, largeText: Boolean = false, target: Int? = null) {
        scenario.onActivity { activity ->
            val activityContext = object : ContextWrapper(activity) {
                override fun getSharedPreferences(name: String, mode: Int) =
                    if (name == "vesna_launcher") context.getSharedPreferences(fixtureName, mode)
                    else super.getSharedPreferences(name, mode)
            }
            activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(
                    LocalContext provides activityContext,
                    LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
                    LocalDensity provides Density(density.density, if (largeText) 2f else density.fontScale),
                ) {
                    VesnaTheme(dark = false) {
                        SearchSettingsScreen(onBack = { backCount.incrementAndGet() }, searchTarget = target)
                    }
                }
            }
        }
    }

    private fun labelledActionable(label: String, checkable: Boolean = false): AccessibilityNodeInfo? =
        find { node ->
            node.isClickable && (!checkable || node.isCheckable) && node.hasLabel(label)
        }?.takeIf { node ->
            node.refresh() && node.isVisibleToUser && node.isClickable &&
                (!checkable || node.isCheckable) && node.hasLabel(label)
        }

    private fun AccessibilityNodeInfo.hasLabel(label: String): Boolean {
        fun matches(value: CharSequence?): Boolean = value?.toString()?.let { it == label || it.startsWith("$label. ") } == true
        if (matches(text) || matches(contentDescription)) return true
        for (index in 0 until childCount) if (getChild(index)?.hasLabel(label) == true) return true
        return false
    }

    private fun modeControl(): AccessibilityNodeInfo {
        val label = context.getString(R.string.search_settings_mode)
        return scrollTo { it.isClickable && it.hasLabel(label) }
    }

    private fun assertNoClickableDescendants(node: AccessibilityNodeInfo) {
        for (index in 0 until node.childCount) {
            node.getChild(index)?.let { child ->
                assertFalse(child.isClickable)
                assertNoClickableDescendants(child)
            }
        }
    }

    private fun modeLabel(mode: LauncherSearchMode): String = context.getString(if (mode == LauncherSearchMode.IMMERSIVE) R.string.search_settings_mode_immersive else R.string.search_settings_mode_window)

    private fun AccessibilityNodeInfo.hasStateDescription(label: String, state: String): Boolean {
        if (hasLabel(label) && AccessibilityNodeInfoCompat.wrap(this).stateDescription?.toString() == state) return true
        for (index in 0 until childCount) if (getChild(index)?.hasStateDescription(label, state) == true) return true
        return false
    }

    private fun selectMode(mode: LauncherSearchMode) {
        val button = modeControl()
        val title = context.getString(R.string.search_settings_mode)
        assertEquals("android.widget.Button", button.className?.toString())
        assertNoClickableDescendants(button)
        assertTrue(button.hasStateDescription(title, modeLabel(preferences.mode)))
        assertTrue(button.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        val modes = listOf(LauncherSearchMode.IMMERSIVE, LauncherSearchMode.WINDOW)
        var previousBounds: List<Rect>? = null
        var stableSince = 0L
        assertTrue("Search mode menu bounds did not settle", until {
            val bounds = modes.map { optionMode ->
                labelledActionable(modeLabel(optionMode))?.let { option ->
                    Rect().also { option.getBoundsInScreen(it) }
                }
            }
            val now = SystemClock.uptimeMillis()
            if (bounds.any { it == null || it.isEmpty }) {
                previousBounds = null
                stableSince = 0L
                false
            } else if (bounds != previousBounds) {
                previousBounds = bounds.filterNotNull()
                stableSince = now
                false
            } else {
                now - stableSince >= 200
            }
        })
        for (optionMode in modes) {
            val option = requireNotNull(labelledActionable(modeLabel(optionMode)))
            assertEquals("android.widget.RadioButton", option.className?.toString())
            assertTrue(option.isCheckable)
            assertEquals(optionMode == preferences.mode, option.isChecked)
            assertTrue(option.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
            assertTouchTarget(option)
            assertNoClickableDescendants(option)
        }
        val bounds = modes.map { optionMode ->
            Rect().also { requireNotNull(labelledActionable(modeLabel(optionMode))).getBoundsInScreen(it) }
        }
        assertFalse("Search mode touch targets overlap", Rect.intersects(bounds[0], bounds[1]))
        assertTrue(requireNotNull(labelledActionable(modeLabel(mode))).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertTrue(until {
            preferences.mode == mode &&
                modes.all { labelledActionable(modeLabel(it)) == null } &&
                labelledActionable(title)?.hasStateDescription(title, modeLabel(mode)) == true
        })
        automation.waitForIdle(200, 4_000)
    }

    private fun checkable(@StringRes title: Int): AccessibilityNodeInfo {
        val detail = when (title) {
            R.string.search_settings_limit_apps -> R.string.search_settings_limit_apps_detail
            R.string.search_settings_microresults -> R.string.search_settings_microresults_detail
            R.string.search_settings_shortcuts -> R.string.search_settings_shortcuts_detail
            R.string.search_settings_folders -> R.string.search_settings_folders_detail
            R.string.search_settings_private_keyboard -> R.string.search_settings_private_keyboard_detail
            else -> error("Unknown setting: $title")
        }
        val label = "${context.getString(title)}. ${context.getString(detail)}"
        val node = scrollTo { it.isClickable && it.isCheckable && it.hasLabel(label) }
        if (title == R.string.search_settings_shortcuts) {
            val switchRoleId = context.resources.getIdentifier("switch_role", "string", context.packageName)
            val hasSwitchRole = switchRoleId != 0 &&
                AccessibilityNodeInfoCompat.wrap(node).roleDescription?.toString() == context.getString(switchRoleId)
            assertTrue(node.className?.toString() == "android.widget.Switch" || hasSwitchRole)
        } else {
            assertEquals("android.widget.CheckBox", node.className?.toString())
        }
        assertNoClickableDescendants(node)
        return node
    }

    private fun toggle(@StringRes title: Int) {
        val node = checkable(title)
        val expected = !node.isChecked
        assertTrue(context.getString(title), node.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        assertChecked(title, expected)
    }

    private fun assertChecked(@StringRes title: Int, expected: Boolean) {
        val preferenceValue: () -> Boolean = when (title) {
            R.string.search_settings_limit_apps -> { { preferences.limitAppsToOneRow } }
            R.string.search_settings_microresults -> { { preferences.microresultsEnabled } }
            R.string.search_settings_shortcuts -> { { preferences.shortcutsEnabled } }
            R.string.search_settings_folders -> { { preferences.foldersEnabled } }
            R.string.search_settings_private_keyboard -> { { preferences.privateKeyboard } }
            else -> error("Unknown setting: $title")
        }
        checkable(title)
        val label = context.getString(title)
        var accessibilityState: Boolean? = null
        var preferenceState: Boolean? = null
        val matches = until {
            accessibilityState = labelledActionable(label, checkable = true)?.isChecked
            preferenceState = preferenceValue()
            accessibilityState == expected && preferenceState == expected
        }
        assertTrue("$label: expected=$expected, accessibility=$accessibilityState, preference=$preferenceState", matches)
    }

    private fun assertPreview(mode: LauncherSearchMode, microresults: Boolean): AccessibilityNodeInfo {
        val expected = "${context.getString(R.string.settings_tab_search)}, ${modeLabel(mode)}"
        var node: AccessibilityNodeInfo? = null
        assertTrue("Missing preview: $expected", until {
            node = find { it.contentDescription?.toString() == expected }
            node != null
        })
        val hint = context.getString(R.string.drawer_search_hint)
        assertTrue("Missing search input: $hint", until {
            find { it.className?.toString() == "android.widget.EditText" && it.contentDescription?.toString() == hint } != null
        })
        assertEquals(microresults, preferences.microresultsEnabled)
        return requireNotNull(node)
    }

    private fun assertTouchTarget(node: AccessibilityNodeInfo) {
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
        assertTrue("Touch target is too narrow: $bounds", bounds.width() >= minimum)
        assertTrue("Touch target is too short: $bounds", bounds.height() >= minimum)
    }

    private fun visibleBounds(node: AccessibilityNodeInfo): Rect {
        if (!node.refresh()) return Rect()
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty) return Rect()
        node.window?.let { window ->
            val windowBounds = Rect()
            window.getBoundsInScreen(windowBounds)
            if (!bounds.intersect(windowBounds)) return Rect()
        }
        var parent = node.parent
        while (parent != null) {
            if (!parent.refresh()) return Rect()
            if (parent.isScrollable) {
                if (!parent.isVisibleToUser) return Rect()
                val parentBounds = Rect()
                parent.getBoundsInScreen(parentBounds)
                if (!bounds.intersect(parentBounds)) return Rect()
            }
            parent = parent.parent
        }
        return bounds
    }

    private fun scrollTo(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val minimum = ceil(48 * context.resources.displayMetrics.density).toInt() - 1
        fun target(requireVisibleSize: Boolean): AccessibilityNodeInfo? = find { node ->
            if (!predicate(node) || !node.refresh() || !node.isVisibleToUser || !predicate(node)) {
                false
            } else if (!requireVisibleSize) {
                true
            } else {
                val bounds = visibleBounds(node)
                if (node.isClickable) bounds.width() >= minimum && bounds.height() >= minimum
                else !bounds.isEmpty
            }
        }
        fun isVerticalScroller(node: AccessibilityNodeInfo): Boolean =
            node.isScrollable && (node.className?.toString() == "android.widget.ScrollView" ||
                node.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id ||
                    it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id })

        val deadline = SystemClock.uptimeMillis() + 8_000
        var direction = AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        var stableBounds: Rect? = null
        var stableSince = 0L
        while (SystemClock.uptimeMillis() < deadline) {
            val full = target(true)
            if (full != null) {
                val bounds = visibleBounds(full)
                if (bounds.isEmpty) {
                    stableBounds = null
                    SystemClock.sleep(50)
                    continue
                }
                val now = SystemClock.uptimeMillis()
                if (bounds != stableBounds) {
                    stableBounds = Rect(bounds)
                    stableSince = now
                } else if (now - stableSince >= 150) {
                    return full
                }
                SystemClock.sleep(50)
                continue
            }
            stableBounds = null
            var partial = target(false)
            if (partial != null && partial.isClickable &&
                partial.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id } &&
                partial.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SHOW_ON_SCREEN.id)
            ) {
                automation.waitForIdle(200, 2_000)
                partial = target(false)
                if (target(true) != null) continue
            }
            var ancestor = partial?.parent
            var scroll: AccessibilityNodeInfo? = null
            while (ancestor != null) {
                if (ancestor.isVisibleToUser && isVerticalScroller(ancestor) && !ancestor.isInPreview()) {
                    scroll = ancestor
                    break
                }
                ancestor = ancestor.parent
            }
            if (scroll == null) {
                scroll = freshRoot()?.findAllVisible { isVerticalScroller(it) && !it.isInPreview() }?.lastOrNull()
            }
            // Compose accessibility scrolling advances a full viewport and can leave a row clipped at both page boundaries.
            if (partial != null && scroll != null) {
                val viewport = visibleBounds(scroll)
                val bounds = Rect().also { partial.getBoundsInScreen(it) }
                if (!viewport.isEmpty) {
                    val x = viewport.centerX()
                    val distance = (viewport.height() / 3).coerceAtLeast(1)
                    val start = viewport.centerY()
                    val towardTop = bounds.top < viewport.top ||
                        (bounds.bottom <= viewport.bottom && bounds.centerY() < viewport.centerY())
                    val end = if (towardTop) start + distance else start - distance
                    ParcelFileDescriptor.AutoCloseInputStream(
                        automation.executeShellCommand("input swipe $x $start $x $end 500")
                    ).use { it.readBytes() }
                    automation.waitForIdle(200, 2_000)
                } else {
                    SystemClock.sleep(50)
                }
            } else if (scroll != null && scroll.refresh() && scroll.isVisibleToUser &&
                isVerticalScroller(scroll) && !scroll.isInPreview() &&
                scroll.actionList.any { it.id == direction } && scroll.performAction(direction)
            ) {
                automation.waitForIdle(200, 2_000)
            } else {
                direction = if (direction == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                    AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                SystemClock.sleep(50)
            }
        }
        throw AssertionError("Setting was not reachable by scrolling")
    }

    private fun AccessibilityNodeInfo.isInPreview(): Boolean {
        val prefix = "${context.getString(R.string.settings_tab_search)}, "
        var node: AccessibilityNodeInfo? = this
        while (node != null) {
            if (node.contentDescription?.toString()?.startsWith(prefix) == true) return true
            node = node.parent
        }
        return false
    }

    private fun freshRoot(): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        return automation.rootInActiveWindow
    }

    private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        freshRoot()?.findVisible(predicate)

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun AccessibilityNodeInfo.findAllVisible(predicate: (AccessibilityNodeInfo) -> Boolean): List<AccessibilityNodeInfo> {
        val matches = mutableListOf<AccessibilityNodeInfo>()
        if (isVisibleToUser && predicate(this)) matches.add(this)
        for (index in 0 until childCount) {
            getChild(index)?.let { matches.addAll(it.findAllVisible(predicate)) }
        }
        return matches
    }

    private fun until(predicate: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (predicate()) return true
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        return false
    }
}
