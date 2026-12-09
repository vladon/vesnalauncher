package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.SettingsActivity
import dev.vladon.vesna.launcher.settings.VesnaTheme
import dev.vladon.vesna.launcher.workspace.FolderAction
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FolderEditAppsDialogTest {
    @Test
    fun checkedProfileRowsRetainTheirIconsAndWorkInRtlAtLargeTextSizesLightTheme() =
        exerciseProfileRows(dark = false)

    @Test
    fun checkedProfileRowsRetainTheirIconsAndWorkInRtlAtLargeTextSizesDarkTheme() =
        exerciseProfileRows(dark = true)

    private fun exerciseProfileRows(dark: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val personal = LauncherApp(AppKey("qa.mail", "Main"), "Mail", ColorDrawable(Color.RED))
        val work = LauncherApp(AppKey("qa.mail", "Main", 12), "Mail", ColorDrawable(Color.BLUE), badgedLabel = "Mail (Work)")
        val extra = LauncherApp(AppKey("qa.extra", "Main"), "Other", ColorDrawable(Color.GREEN))
        val initial = setOf(personal.key)
        val selected = mutableStateOf(initial)
        val visible = mutableStateOf(true)
        val saved = AtomicReference<Set<AppKey>>()

        fun root(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.rootInActiveWindow
        }
        fun find(label: String): AccessibilityNodeInfo? = root()?.findVisible {
            it.text?.toString() == label || it.contentDescription?.toString() == label
        }
        fun row(label: String): AccessibilityNodeInfo? {
            val node = root()?.findVisible { it.contentDescription?.toString() == label }
            return generateSequence(node) { it.parent }.firstOrNull { it.isCheckable }
        }
        fun clickRow(label: String) {
            await { row(label) != null }
            assertTrue("Cannot activate $label", requireNotNull(row(label)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        fun click(label: String) {
            await { find(label) != null }
            val target = generateSequence(find(label)) { it.parent }.firstOrNull { it.isClickable }
            assertTrue("Cannot activate $label", requireNotNull(target).performAction(AccessibilityNodeInfo.ACTION_CLICK))
        }
        fun back() {
            ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand("input keyevent ${KeyEvent.KEYCODE_BACK}"),
            ).use { it.readBytes() }
        }
        fun reopen() = instrumentation.runOnMainSync { visible.value = true }

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            withAxDiagnostics(automation) {
                fun render() = scenario.onActivity { activity ->
                    activity.setContent {
                        val density = LocalDensity.current
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Rtl,
                            LocalDensity provides Density(density.density, 1.7f),
                        ) {
                            VesnaTheme(dark = dark) {
                                if (visible.value) FolderEditAppsDialog(
                                    apps = listOf(personal, work, extra), initial = initial, selected = selected.value,
                                    profileAvailable = { true },
                                    onToggle = { key -> selected.value = if (key in selected.value) selected.value - key else selected.value + key },
                                    onDismiss = { selected.value = initial; visible.value = false },
                                    onSave = { saved.set(selected.value); visible.value = false },
                                )
                            }
                        }
                    }
                }
                render()
                await { row("Mail") != null && row("Mail (Work)") != null }
                automation.waitForIdle(100, 2_000)
                assertEquals(true, row("Mail")?.isChecked)
                assertEquals(false, row("Mail (Work)")?.isChecked)
                fun visibleLabel(description: String): String? =
                    row(description)?.findVisible { it.className?.toString() == "android.widget.TextView" }?.text?.toString()
                assertEquals("Personal visible label", personal.label, visibleLabel("Mail"))
                assertEquals("Work visible label", work.label, visibleLabel("Mail (Work)"))
                val bounds = Rect().apply { requireNotNull(row("Mail")).getBoundsInScreen(this) }
                val workBounds = Rect().apply { requireNotNull(row("Mail (Work)")).getBoundsInScreen(this) }
                val iconX = bounds.right - (36 * context.resources.displayMetrics.density).toInt()
                val workIconX = workBounds.right - (36 * context.resources.displayMetrics.density).toInt()
                val screenshot = requireNotNull(automation.takeScreenshot())
                try {
                    assertEquals("The row must render its real app artwork", Color.RED, screenshot.getPixel(iconX, bounds.centerY()))
                    assertEquals("The work row must render its real app artwork", Color.BLUE, screenshot.getPixel(workIconX, workBounds.centerY()))
                } finally {
                    screenshot.recycle()
                }
                clickRow("Mail")
                clickRow("Mail (Work)")
                await { row("Mail")?.isChecked == false && row("Mail (Work)")?.isChecked == true }
                val added = context.resources.getQuantityString(R.plurals.folder_edit_added, 1, 1)
                val removed = context.resources.getQuantityString(R.plurals.folder_edit_removed, 1, 1)
                assertTrue(find(context.getString(R.string.folder_edit_changes, added, removed)) != null)
                click(context.getString(R.string.folder_edit_close))
                assertEquals(initial, selected.value)
                reopen()
                await { row("Mail")?.isChecked == true }
                clickRow("Mail (Work)")
                back()
                await { !visible.value }
                assertEquals(initial, selected.value)
                reopen()
                await { row("Mail")?.isChecked == true }
                clickRow("Mail")
                clickRow("Mail (Work)")
                click(context.getString(R.string.rename_save))
                assertEquals(setOf(work.key), saved.get())
            }
        }
    }

    @Test
    fun lastAppCanBeScrolledFocusedAndSavedAboveFooterAtLargeRtlTextSize() =
        exerciseLastAppFocus(viaDpad = false)

    @Test
    fun keyboardFocusRevealsLastAppAboveFooterAtLargeRtlTextSize() =
        exerciseLastAppFocus(viaDpad = true)

    private fun exerciseLastAppFocus(viaDpad: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val apps = (0 until 30).map { index ->
            LauncherApp(AppKey("qa.app$index", "Main"), "App $index", ColorDrawable(Color.RED))
        }
        val appDescriptions = apps.map { it.accessibilityLabel }.toSet()
        val selected = mutableStateOf(emptySet<AppKey>())
        val saved = AtomicReference<Set<AppKey>>()
        fun root(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.rootInActiveWindow
        }
        fun row(description: String): AccessibilityNodeInfo? {
            val node = root()?.findVisible { it.contentDescription?.toString() == description }
            return generateSequence(node) { it.parent }.firstOrNull { it.isCheckable }
        }
        fun lastRow() = row(apps.last().accessibilityLabel)
        fun saveButton(): AccessibilityNodeInfo? {
            val label = root()?.findVisible { it.text?.toString() == context.getString(R.string.rename_save) }
            return generateSequence(label) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
        }
        fun bounds(node: AccessibilityNodeInfo) = Rect().apply { node.getBoundsInScreen(this) }
        fun appRow(): AccessibilityNodeInfo? {
            val node = root()?.findVisible {
                val description = it.contentDescription?.toString()
                description != null && description in appDescriptions
            }
            return generateSequence(node) { it.parent }.firstOrNull { it.isCheckable }
        }
        fun visibleRows(): List<String> {
            val rows = mutableListOf<String>()
            fun visit(node: AccessibilityNodeInfo) {
                val description = node.contentDescription?.toString()
                if (node.isVisibleToUser && description != null && description in appDescriptions) {
                    val row = generateSequence(node) { it.parent }.firstOrNull { it.isCheckable }
                    if (row != null && row.isVisibleToUser) rows.add("$description:${bounds(row)}")
                }
                for (index in 0 until node.childCount) node.getChild(index)?.let(::visit)
            }
            root()?.let(::visit)
            return rows
        }

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            withAxDiagnostics(automation) {
                scenario.onActivity { activity ->
                    activity.setContent {
                        val density = LocalDensity.current
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Rtl,
                            LocalDensity provides Density(density.density, 1.7f),
                        ) {
                            VesnaTheme(dark = false) {
                                FolderEditAppsDialog(
                                    apps = apps, initial = emptySet(), selected = selected.value,
                                    profileAvailable = { true },
                                    onToggle = { key -> selected.value = if (key in selected.value) selected.value - key else selected.value + key },
                                    onDismiss = {}, onSave = { saved.set(selected.value) },
                                )
                            }
                        }
                    }
                }
                await { root()?.findVisible { it.isScrollable } != null && saveButton() != null }
                val saveBounds = bounds(requireNotNull(saveButton()))
                val windowBounds = bounds(requireNotNull(root()))
                val x = windowBounds.right - 24 * context.resources.displayMetrics.density
                val y = saveBounds.centerY().toFloat()
                val time = SystemClock.uptimeMillis()
                val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0)
                val up = MotionEvent.obtain(time, time + 1, MotionEvent.ACTION_UP, x, y, 0)
                try {
                    assertTrue(automation.injectInputEvent(down, true))
                    assertTrue(automation.injectInputEvent(up, true))
                } finally {
                    down.recycle()
                    up.recycle()
                }
                instrumentation.waitForIdleSync()
                assertTrue("Tapping the footer must not toggle an obscured app", selected.value.isEmpty())
                val footerScreenshot = requireNotNull(automation.takeScreenshot())
                val footerTop = try {
                    val sampleX = windowBounds.left + (10 * context.resources.displayMetrics.density).toInt()
                    val sampleY = saveBounds.centerY()
                    val footerColor = footerScreenshot.getPixel(sampleX, sampleY)
                    var top = sampleY
                    while (top > windowBounds.top && footerScreenshot.getPixel(sampleX, top - 1) == footerColor) top--
                    assertTrue("Could not locate the footer's upper edge: top=$top, save=$saveBounds", top > windowBounds.top && top <= saveBounds.top)
                    top
                } finally {
                    footerScreenshot.recycle()
                }
                val obscuredIconPoint = (windowBounds.right - (36 * context.resources.displayMetrics.density).toInt()) to
                    ((footerTop + saveBounds.centerY()) / 2)
                val overlayTime = SystemClock.uptimeMillis()
                val overlayDown = MotionEvent.obtain(overlayTime, overlayTime, MotionEvent.ACTION_DOWN,
                    obscuredIconPoint.first.toFloat(), obscuredIconPoint.second.toFloat(), 0)
                val overlayUp = MotionEvent.obtain(overlayTime, overlayTime + 1, MotionEvent.ACTION_UP,
                    obscuredIconPoint.first.toFloat(), obscuredIconPoint.second.toFloat(), 0)
                try {
                    assertTrue(automation.injectInputEvent(overlayDown, true))
                    assertTrue(automation.injectInputEvent(overlayUp, true))
                } finally {
                    overlayDown.recycle()
                    overlayUp.recycle()
                }
                instrumentation.waitForIdleSync()
                assertTrue("Tapping an obscured app area beneath the footer must not toggle it", selected.value.isEmpty())
                repeat(12) { attempt ->
                    if (lastRow() == null) {
                        val before = visibleRows()
                        val row = appRow() ?: throw AssertionError("No visible app row before scroll $attempt; rows=$before")
                        val list = generateSequence(row.parent) { it.parent }.firstOrNull { it.isScrollable }
                            ?: throw AssertionError("No scrollable app-list ancestor before scroll $attempt; rows=$before")
                        val actions = list.actionList.map { it.id }
                        assertTrue("Forward scroll is not advertised on attempt $attempt; actions=$actions, rows=$before",
                            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD in actions)
                        assertTrue("App-list scroll failed on attempt $attempt; actions=$actions, rows=$before",
                            list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                        var previous = before
                        var changedAt = SystemClock.uptimeMillis()
                        await("App-list scroll $attempt did not settle; before=$before") {
                            val current = visibleRows()
                            val now = SystemClock.uptimeMillis()
                            if (current != previous) {
                                previous = current
                                changedAt = now
                            }
                            current != before && now - changedAt >= 150
                        }
                    }
                }
                await { lastRow() != null }
                val minimumRowHeight = (64 * context.resources.displayMetrics.density).toInt()
                fun lastRowFullyVisible(): Boolean {
                    val row = lastRow() ?: return false
                    val list = generateSequence(row.parent) { it.parent }.firstOrNull { it.isScrollable } ?: return false
                    val label = row.findVisible {
                        it.className?.toString() == "android.widget.TextView" && it.text?.toString() == apps.last().label
                    } ?: return false
                    val rowBounds = bounds(row)
                    val listBounds = bounds(list)
                    val labelBounds = bounds(label)
                    return rowBounds.top >= listBounds.top && rowBounds.bottom <= listBounds.bottom &&
                        rowBounds.bottom <= footerTop && rowBounds.height() >= minimumRowHeight &&
                        listBounds.contains(labelBounds) && labelBounds.bottom <= footerTop
                }
                var focusPreparation = "hardware DPAD"
                if (viaDpad) {
                    val previousDescription = apps[apps.lastIndex - 1].accessibilityLabel
                    await { row(previousDescription) != null }
                    assertTrue("The preceding app must accept input focus",
                        requireNotNull(row(previousDescription)).performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                    await("The preceding app did not focus above the footer") {
                        val previous = row(previousDescription)
                        previous != null && previous.isFocused && bounds(previous).bottom <= footerTop
                    }
                    val keyTime = SystemClock.uptimeMillis()
                    val down = KeyEvent(keyTime, keyTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, 0)
                    val up = KeyEvent(keyTime, keyTime + 1, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN, 0)
                    assertTrue("Could not send DPAD_DOWN", automation.injectInputEvent(down, true))
                    assertTrue("Could not release DPAD_DOWN", automation.injectInputEvent(up, true))
                } else {
                    if (!lastRowFullyVisible()) {
                        val row = requireNotNull(lastRow())
                        val list = generateSequence(row.parent) { it.parent }.firstOrNull { it.isScrollable }
                            ?: throw AssertionError("No scrollable ancestor for the last app")
                        val listActions = list.actionList.map { it.id }
                        assertTrue("Last app list must advertise forward scroll; actions=$listActions",
                            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD in listActions)
                        assertTrue("Last app list must accept forward scroll; actions=$listActions",
                            list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
                    }
                    var previous = visibleRows()
                    var changedAt = SystemClock.uptimeMillis()
                    await("Last app did not settle fully visible within the list above footer top=$footerTop") {
                        val current = visibleRows()
                        val now = SystemClock.uptimeMillis()
                        if (current != previous) {
                            previous = current
                            changedAt = now
                        }
                        lastRowFullyVisible() && now - changedAt >= 150
                    }
                    val row = requireNotNull(lastRow())
                    val label = requireNotNull(row.findVisible {
                        it.className?.toString() == "android.widget.TextView" && it.text?.toString() == apps.last().label
                    })
                    val list = generateSequence(row.parent) { it.parent }.firstOrNull { it.isScrollable }
                        ?: throw AssertionError("No scrollable ancestor for the last app")
                    focusPreparation = "row=${bounds(row)}, label=${bounds(label)}, list=${bounds(list)}, " +
                        "footerTop=$footerTop, visibleRows=${visibleRows()}"
                    assertTrue("The last app must accept keyboard focus",
                        row.performAction(AccessibilityNodeInfo.ACTION_FOCUS))
                }
                await("Last app did not focus above footer top=$footerTop; preparation=$focusPreparation") {
                    val row = lastRow()
                    row != null && row.isFocused && saveButton() != null && lastRowFullyVisible()
                }
                val focusedRow = requireNotNull(lastRow())
                val lastBounds = bounds(focusedRow)
                val list = generateSequence(focusedRow.parent) { it.parent }.firstOrNull { it.isScrollable }
                    ?: throw AssertionError("No scrollable ancestor for the focused last app")
                val listBounds = bounds(list)
                assertTrue("App list must extend beneath the footer: list=$listBounds, footerTop=$footerTop", listBounds.bottom > footerTop)
                val label = requireNotNull(focusedRow.findVisible {
                    it.className?.toString() == "android.widget.TextView" && it.text?.toString() == apps.last().label
                })
                val labelBounds = bounds(label)
                assertTrue("Last app label must be fully within the list and above the footer: label=$labelBounds, list=$listBounds, footerTop=$footerTop",
                    listBounds.contains(labelBounds) && labelBounds.bottom <= footerTop)
                val iconX = lastBounds.right - (36 * context.resources.displayMetrics.density).toInt()
                val screenshot = requireNotNull(automation.takeScreenshot())
                try {
                    val iconColor = screenshot.getPixel(iconX, lastBounds.centerY())
                    assertTrue("Focused app icon must remain red and visible above the footer: icon=$iconColor",
                        Color.red(iconColor) > Color.green(iconColor) &&
                            Color.red(iconColor) > Color.blue(iconColor))
                } finally {
                    screenshot.recycle()
                }
                assertTrue(requireNotNull(lastRow()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                await { selected.value == setOf(apps.last().key) }
                assertTrue(requireNotNull(saveButton()).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                assertEquals(setOf(apps.last().key), saved.get())
            }
        }
    }

    @Test
    fun emptyCatalogueStillAllowsSavingWithoutDroppingUnrepresentedMembership() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val unavailable = AppKey("qa.unavailable", "Main", 12)
        val selected = mutableStateOf(setOf(unavailable))
        val saved = AtomicReference<Set<AppKey>>()
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    VesnaTheme(dark = false) {
                        FolderEditAppsDialog(
                            apps = emptyList(), initial = setOf(unavailable), selected = selected.value,
                            profileAvailable = { false }, onToggle = {}, onDismiss = {},
                            onSave = { saved.set(selected.value) },
                        )
                    }
                }
            }
            fun node(label: String) = automation.rootInActiveWindow?.findVisible {
                it.text?.toString() == label || it.contentDescription?.toString() == label
            }
            await { node(context.getString(R.string.folder_add_apps_empty)) != null }
            val label = context.getString(R.string.rename_save)
            await { node(label) != null }
            val button = generateSequence(node(label)) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
            assertTrue(requireNotNull(button).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            assertEquals(setOf(unavailable), saved.get())
        }
    }

    @Test
    fun folderShortcutNameValidationCancelAndUnnamedPreservation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val info = automation.serviceInfo
        val flags = info.flags
        val title = mutableStateOf("Tools")
        val original = mutableStateOf("Tools")
        val error = mutableStateOf(false)
        val visible = mutableStateOf(true)
        val saved = AtomicReference<String>()
        try {
            info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        VesnaTheme(dark = false) {
                            if (visible.value) FolderEditDialog(
                                title = title.value, originalTitle = original.value,
                                onTitleChange = { title.value = it }, showTitleError = error.value,
                                onTitleErrorChange = { error.value = it },
                                keyboardRequested = false, onKeyboardRequestedChange = {},
                                swipeToOpen = false, onSwipeToOpenChange = {},
                                up = FolderAction.None, down = FolderAction.None, tap = FolderAction.None,
                                upUnavailable = false, downUnavailable = false, tapUnavailable = false,
                                onClear = {}, apps = emptyList(), members = emptyList(), onPick = {},
                                onDismiss = { visible.value = false },
                                onSave = { saved.set(title.value); visible.value = false },
                            )
                        }
                    }
                }
                setShortcutEditorText(automation, "   ")
                clickShortcutEditor(automation, context.getString(R.string.icon_swipe_done))
                await { error.value && shortcutEditorNode(automation, context.getString(R.string.name_required)) != null }
                assertNull(saved.get())
                setShortcutEditorText(automation, "  Corrected  ")
                await { !error.value }
                hideShortcutEditorIme(automation)
                clickShortcutEditor(automation, context.getString(android.R.string.cancel))
                await { !visible.value }
                assertNull(saved.get())

                scenario.onActivity { title.value = "Tools"; visible.value = true }
                setShortcutEditorText(automation, "  Saved  ")
                hideShortcutEditorIme(automation)
                clickShortcutEditor(automation, context.getString(R.string.icon_swipe_done))
                await { saved.get() == "Saved" }

                scenario.onActivity {
                    original.value = ""
                    title.value = ""
                    saved.set(null)
                    visible.value = true
                }
                clickShortcutEditor(automation, context.getString(R.string.icon_swipe_done))
                await { saved.get() == "" }
            }
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    @Test
    fun shortcutQuarantineClearAndReplacementAreDistinctAndPrivate() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val info = automation.serviceInfo
        val flags = info.flags
        val visible = mutableStateOf(true)
        val upUnavailable = mutableStateOf(true)
        val downUnavailable = mutableStateOf(true)
        val clearsUp = AtomicInteger()
        val clearsDown = AtomicInteger()
        val picksUp = AtomicInteger()
        val picksDown = AtomicInteger()
        val saves = AtomicInteger()
        val app = LauncherApp(AppKey("qa.shortcut", "Main"), "Shortcut", ColorDrawable(Color.RED))
        val personal = LauncherApp(AppKey("qa.personal", "Main"), "Personal", ColorDrawable(Color.BLUE))
        val privateTarget = AppKey("private.work.target", "private.work.target.Main", 10)
        try {
            info.flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
            ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
                scenario.onActivity { activity ->
                    activity.setContent {
                        VesnaTheme(dark = false) {
                            if (visible.value) AppShortcutEditDialog(
                                app = app, editor = androidx.compose.runtime.remember { RenameEditorState("Shortcut") },
                                apps = listOf(personal), up = personal.key, down = privateTarget,
                                upUnavailable = upUnavailable.value, downUnavailable = downUnavailable.value,
                                onClearUp = { clearsUp.incrementAndGet(); upUnavailable.value = false },
                                onClearDown = { clearsDown.incrementAndGet(); downUnavailable.value = false },
                                onPickIcon = {}, onPickUp = { picksUp.incrementAndGet() },
                                onPickDown = { picksDown.incrementAndGet() },
                                onDismiss = { visible.value = false }, onSave = { saves.incrementAndGet() },
                                onReset = {},
                            )
                        }
                    }
                }
                val up = context.getString(R.string.icon_swipe_up)
                val down = context.getString(R.string.icon_swipe_down)
                val clearUp = context.getString(R.string.gesture_legacy_clear_label, up)
                val clearDown = context.getString(R.string.gesture_legacy_clear_label, down)
                await { shortcutEditorNode(automation, clearUp) != null && shortcutEditorNode(automation, clearDown) != null }
                clickShortcutEditor(automation, clearDown)
                await { !downUnavailable.value && shortcutEditorNode(automation, context.getString(R.string.folder_action_unavailable)) != null }
                assertEquals(0, clearsUp.get())
                assertEquals(1, clearsDown.get())
                assertEquals(0, picksDown.get())
                assertNull(shortcutEditorRoot(automation)?.findVisible {
                    it.text?.toString()?.contains("private.work.target") == true ||
                        it.contentDescription?.toString()?.contains("private.work.target") == true
                })
                clickShortcutEditor(automation, clearUp)
                val backupNotice = context.getString(R.string.icon_swipe_work_backup_notice)
                await {
                    val row = generateSequence(shortcutEditorNode(automation, up)) { it.parent }
                        .firstOrNull { it.isClickable && it.isEnabled }
                    row?.findVisible {
                        it.text?.toString()?.contains(backupNotice) == true ||
                            it.contentDescription?.toString()?.contains(backupNotice) == true
                    } != null
                }
                assertEquals(1, clearsUp.get())
                assertEquals(0, picksUp.get())
                clickShortcutEditor(automation, up)
                assertEquals(1, picksUp.get())
                assertEquals(0, picksDown.get())
                clickShortcutEditor(automation, context.getString(android.R.string.cancel))
                await { !visible.value }
                assertEquals(0, saves.get())
            }
        } finally {
            info.flags = flags
            automation.serviceInfo = info
        }
    }

    private fun shortcutEditorRoot(automation: UiAutomation): AccessibilityNodeInfo? {
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val title = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.folder_shortcut_edit_title)
        return automation.windows.firstOrNull {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.title?.toString() == title
        }?.root
    }

    private fun shortcutEditorNode(automation: UiAutomation, label: String): AccessibilityNodeInfo? =
        shortcutEditorRoot(automation)?.findVisible {
            listOf(it.text, it.contentDescription).any { value ->
                value?.toString()?.let { text ->
                    text == label || text.lineSequence().any { line -> line.trim() == label } ||
                        text.startsWith("$label, ") || text.startsWith("$label. ")
                } == true
            }
        }

    private fun clickShortcutEditor(automation: UiAutomation, label: String) {
        for (direction in listOf(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)) {
            repeat(8) {
                if (shortcutEditorNode(automation, label) == null) {
                    shortcutEditorRoot(automation)?.findVisible { it.isScrollable }?.performAction(direction)
                    SystemClock.sleep(50)
                }
            }
        }
        await { shortcutEditorNode(automation, label) != null }
        val target = generateSequence(shortcutEditorNode(automation, label)) { it.parent }
            .firstOrNull { it.isClickable && it.isEnabled }
        assertTrue(requireNotNull(target).performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun setShortcutEditorText(automation: UiAutomation, value: String) {
        repeat(8) {
            if (shortcutEditorRoot(automation)?.findVisible { it.isEditable } == null) {
                shortcutEditorRoot(automation)?.findVisible { it.isScrollable }
                    ?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)
                SystemClock.sleep(50)
            }
        }
        await { shortcutEditorRoot(automation)?.findVisible { it.isEditable } != null }
        val field = requireNotNull(shortcutEditorRoot(automation)?.findVisible { it.isEditable })
        assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }))
    }

    private fun hideShortcutEditorIme(automation: UiAutomation) {
        if (automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }) {
            ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand("input keyevent ${KeyEvent.KEYCODE_BACK}"),
            ).use { it.readBytes() }
            await { automation.windows.none { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } }
        }
    }

    private inline fun withAxDiagnostics(automation: UiAutomation, block: () -> Unit) {
        try {
            block()
        } catch (failure: Throwable) {
            if (failure is VirtualMachineError || failure is ThreadDeath || failure is LinkageError) throw failure
            val details = try {
                automation.axDiagnostics()
            } catch (diagnosticFailure: Exception) {
                "Could not capture accessibility diagnostics: $diagnosticFailure"
            }
            throw AssertionError("${failure.message}\n$details", failure)
        }
    }

    private fun UiAutomation.axDiagnostics(): String = buildString {
        if (Build.VERSION.SDK_INT >= 34) clearCache()
        appendLine("Windows: ${windows.joinToString { "id=${it.id} title=${it.title} type=${it.type} focused=${it.isFocused} active=${it.isActive}" }}")
        appendLine("Active accessibility tree:")
        var count = 0
        fun visit(node: AccessibilityNodeInfo, depth: Int) {
            if (count++ >= 120) return
            val bounds = Rect().apply { node.getBoundsInScreen(this) }
            appendLine("${"  ".repeat(depth)}class=${node.className} text=${node.text} desc=${node.contentDescription} " +
                "bounds=$bounds visible=${node.isVisibleToUser} clickable=${node.isClickable} " +
                "checkable=${node.isCheckable} checked=${node.isChecked} focused=${node.isFocused} " +
                "scrollable=${node.isScrollable} actions=${node.actionList.map { it.id }}")
            for (index in 0 until node.childCount) node.getChild(index)?.let { visit(it, depth + 1) }
        }
        rootInActiveWindow?.let { visit(it, 0) } ?: appendLine("<no active root>")
        if (count > 120) appendLine("<tree truncated>")
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }

    private fun await(message: String = "Expected folder editor state was not reached", condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            if (condition()) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError(message)
    }
}
