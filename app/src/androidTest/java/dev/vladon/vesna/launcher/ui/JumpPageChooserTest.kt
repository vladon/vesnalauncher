package dev.vladon.vesna.launcher.ui

import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.settings.PageTarget
import dev.vladon.vesna.launcher.settings.SettingsActivity
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JumpPageChooserTest {
    @Test
    fun singlePageCancelPreservesBindingAndMultiplePagesSelectTheChosenTarget() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val generation = UUID.randomUUID().toString()
        val first = PageTarget(generation, 1)
        val second = PageTarget(generation, 7)
        val original = PageTarget(UUID.randomUUID().toString(), 12)
        val selected = AtomicReference(original)
        val pages = mutableStateOf(listOf(first))
        val visible = mutableStateOf(true)
        fun node(label: String): AccessibilityNodeInfo? = automation.rootInActiveWindow?.findVisible {
            it.text?.toString() == label || it.contentDescription?.toString() == label
        }
        fun await(condition: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5_000
            do { if (condition()) return; SystemClock.sleep(30) } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError("Page chooser did not reach the expected state")
        }
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    if (visible.value) JumpPageList(pages.value, onDismiss = { visible.value = false }, onSelect = {
                        selected.set(it)
                        visible.value = false
                    })
                }
            }
            val firstLabel = context.getString(R.string.jump_page_number, 1)
            val secondLabel = context.getString(R.string.jump_page_number, 2)
            await { node(firstLabel) != null }
            assertTrue(node(secondLabel) == null)
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            await { !visible.value }
            assertEquals(original, selected.get())

            scenario.onActivity { visible.value = true }
            await { node(firstLabel) != null }
            val firstText = requireNotNull(node(firstLabel))
            val firstRow = generateSequence(firstText) { it.parent }.firstOrNull { it.isClickable }
            assertTrue(requireNotNull(firstRow).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await { !visible.value }
            assertEquals(first, selected.get())

            scenario.onActivity { pages.value = listOf(first, second); visible.value = true }
            await { node(firstLabel) != null && node(secondLabel) != null }
            val text = requireNotNull(node(secondLabel))
            val row = generateSequence(text) { it.parent }.firstOrNull { it.isClickable }
            assertTrue(requireNotNull(row).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await { !visible.value }
            assertEquals(second, selected.get())
        }
    }

    private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (isVisibleToUser && predicate(this)) return this
        for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
        return null
    }
}
