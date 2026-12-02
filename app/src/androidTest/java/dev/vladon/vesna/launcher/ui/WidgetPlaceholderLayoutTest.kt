package dev.vladon.vesna.launcher.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import java.util.concurrent.FutureTask
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class WidgetPlaceholderLayoutTest {
    @Test
    fun placeholderFitsScaledCellsAndKeepsItsFullAccessibleDescription() {
        val task = FutureTask<Unit> {
            val base = ApplicationProvider.getApplicationContext<Context>()
            for (locale in listOf(Locale.ENGLISH, Locale("ru"))) {
                for (night in listOf(Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES)) {
                    for (scale in listOf(1f, 1.5f, 2f)) {
                        val configuration = Configuration(base.resources.configuration).apply {
                            setLocale(locale)
                            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
                            densityDpi = 160
                            fontScale = scale
                        }
                        val context = base.createConfigurationContext(configuration)
                        val cell = WidgetCellView(context).apply {
                            contentDescription = context.getText(R.string.widget_cell_description)
                            setOnClickListener { }
                            installHost(null)
                        }
                        val label = cell.getChildAt(0) as TextView
                        val fullText = context.getString(R.string.widget_unavailable)
                        val color = (label.background as GradientDrawable).color!!.defaultColor
                        assertEquals(255, Color.alpha(color))
                        assertTrue("Placeholder text needs contrast on any wallpaper",
                            ColorUtils.calculateContrast(label.currentTextColor, color) >= 4.5)
                        assertEquals(TypedValue.applyDimension(
                            TypedValue.COMPLEX_UNIT_SP, 12f, context.resources.displayMetrics,
                        ), label.textSize, 0.01f)

                        fun layout(widthDp: Int, heightDp: Int) {
                            val density = context.resources.displayMetrics.density
                            val width = (widthDp * density).roundToInt()
                            val height = (heightDp * density).roundToInt()
                            cell.measure(
                                MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY),
                            )
                            cell.layout(0, 0, width, height)
                            val textLayout = label.layout
                            val availableWidth = label.width - label.compoundPaddingLeft - label.compoundPaddingRight
                            val availableHeight = label.height - label.compoundPaddingTop - label.compoundPaddingBottom
                            assertTrue("Text must fit vertically for $locale, $scale, ${widthDp}x$heightDp",
                                textLayout.height <= availableHeight)
                            assertEquals(label.text.length, textLayout.getLineEnd(textLayout.lineCount - 1))
                            for (line in 0 until textLayout.lineCount) {
                                assertTrue("Text must fit horizontally for $locale, $scale, ${widthDp}x$heightDp",
                                    textLayout.getLineMax(line) <= availableWidth + 0.5f)
                                val end = textLayout.getLineEnd(line)
                                if (line < textLayout.lineCount - 1 && end in 1 until label.text.length) {
                                    assertFalse("A word must not be split across lines",
                                        label.text[end - 1].isLetterOrDigit() && label.text[end].isLetterOrDigit())
                                }
                            }
                            val node = cell.createAccessibilityNodeInfo()
                            assertEquals(fullText, node.contentDescription.toString())
                            assertTrue(node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK &&
                                it.label.toString() == context.getString(R.string.widget_options) })
                            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, label.importantForAccessibility)
                        }

                        layout(512, 512)
                        assertEquals(fullText, label.text.toString())
                        layout(68, if (scale == 1f) 68 else if (scale == 1.5f) 65 else 62)
                        assertNotEquals("A 1x1 cell needs concise visible copy", fullText, label.text.toString())
                        if (scale == 2f) {
                            assertTrue(label.text.toString() in listOf(
                                context.getString(R.string.widget_unavailable_short),
                                context.getString(R.string.widget_unavailable_symbol),
                            ))
                            layout(48, 62)
                            assertEquals(context.getString(R.string.widget_unavailable_symbol), label.text.toString())
                        }
                        layout(144, if (scale == 2f) 132 else 144)
                        if (scale == 1f) {
                            assertEquals(fullText, label.text.toString())
                        } else if (scale == 2f) {
                            assertTrue(label.text.toString() in listOf(
                                fullText,
                                context.getString(R.string.widget_unavailable_action_hint),
                            ))
                        }
                        layout(512, 512)
                        assertEquals("Full visible guidance should return when room permits", fullText, label.text.toString())

                        var options = 0
                        cell.onWidgetAccessibilityOptions = { options++ }
                        assertTrue(cell.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                        assertEquals(1, options)
                        cell.installHost(View(context))
                        assertFalse(cell.isLongClickable)
                        assertEquals(context.getString(R.string.widget_cell_description),
                            cell.contentDescription?.toString())
                    }
                }
            }
        }
        InstrumentationRegistry.getInstrumentation().runOnMainSync(task)
        task.get()
    }

    @Test
    fun dpadLongPressOpensOptionsWithoutAlsoClicking() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val clicks = AtomicInteger()
        val options = AtomicInteger()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            lateinit var cell: WidgetCellView
            scenario.onActivity { activity ->
                cell = WidgetCellView(activity).apply {
                    contentDescription = activity.getText(R.string.widget_cell_description)
                    installHost(null)
                    setOnClickListener { clicks.incrementAndGet() }
                    onWidgetAccessibilityOptions = { options.incrementAndGet() }
                }
                val size = (96 * activity.resources.displayMetrics.density).roundToInt()
                activity.addContentView(cell, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.START))
            }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
            scenario.onActivity { assertTrue("The placeholder should accept keyboard focus", cell.requestFocus()) }
            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(1, clicks.get())
            assertEquals(0, options.get())

            val downTime = SystemClock.uptimeMillis()
            instrumentation.sendKeySync(KeyEvent(downTime, downTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
            SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 200)
            instrumentation.sendKeySync(KeyEvent(downTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
            assertEquals("A keyboard hold should open widget options", 1, options.get())
            assertEquals("Releasing a long press must not also click", 1, clicks.get())
            scenario.onActivity { activity ->
                assertEquals(activity.getString(R.string.widget_unavailable),
                    cell.createAccessibilityNodeInfo().contentDescription.toString())
                cell.installHost(View(activity))
                assertEquals(activity.getString(R.string.widget_cell_description),
                    cell.createAccessibilityNodeInfo().contentDescription.toString())
            }
        }
    }

    @Test
    fun clickableWidgetChildReceivesTapsButNotTheEndOfAHoldOrDrag() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val clicks = AtomicInteger()
        val longPresses = AtomicInteger()
        val progress = AtomicInteger()
        val endings = mutableListOf<Boolean>()
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            lateinit var cell: WidgetCellView
            lateinit var child: TextView
            scenario.onActivity { activity ->
                child = TextView(activity).apply {
                    setOnClickListener { clicks.incrementAndGet() }
                }
                val host = FrameLayout(activity).apply {
                    addView(child, FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT,
                    ))
                }
                cell = WidgetCellView(activity).apply {
                    installHost(host)
                    onWidgetLongPress = { longPresses.incrementAndGet() }
                    onWidgetDragProgress = { _, _ -> progress.incrementAndGet() }
                    onWidgetDragEnd = { _, _, cancelled -> endings.add(cancelled) }
                }
                val size = (96 * activity.resources.displayMetrics.density).roundToInt()
                activity.addContentView(cell, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.START))
            }
            instrumentation.waitForIdleSync()

            fun event(downTime: Long, action: Int, x: Float, y: Float) {
                instrumentation.runOnMainSync {
                    val motion = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0)
                    try {
                        cell.dispatchTouchEvent(motion)
                    } finally {
                        motion.recycle()
                    }
                }
            }

            fun stream(hold: Boolean, move: Boolean = false, cancel: Boolean = false) {
                val downTime = SystemClock.uptimeMillis()
                val x = cell.width / 2f
                val y = cell.height / 2f
                event(downTime, MotionEvent.ACTION_DOWN, x, y)
                if (hold) {
                    SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 150)
                    instrumentation.runOnMainSync { assertFalse(child.isPressed) }
                }
                if (move) event(downTime, MotionEvent.ACTION_MOVE, x + 20f, y + 20f)
                event(downTime, if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP,
                    if (move) x + 20f else x, if (move) y + 20f else y)
                instrumentation.waitForIdleSync()
            }

            stream(hold = false)
            assertEquals(1, clicks.get())
            stream(hold = true)
            assertEquals(1, clicks.get())
            stream(hold = true, move = true)
            assertEquals(1, clicks.get())
            stream(hold = true, cancel = true)
            assertEquals(1, clicks.get())
            stream(hold = false)
            assertEquals(2, clicks.get())
            assertEquals(3, longPresses.get())
            assertTrue("A move after a hold should report drag progress", progress.get() > 0)
            assertEquals(listOf(false, false, true), endings)
        }
    }
}
