package dev.vladon.vesna.launcher.ui

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeDragTargetsViewTest {
    @Test
    fun hitTestingUsesVisibleTargetRowsAndStopsAfterHide() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = FrameLayout(context)
        val targets = HomeDragTargetsView(context)
        root.addView(targets, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        ))
        targets.show(listOf(HomeDragTarget.REMOVE, HomeDragTarget.INFO, HomeDragTarget.UNINSTALL))
        root.measure(
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, 480, 800)

        for ((index, expected) in listOf(HomeDragTarget.REMOVE, HomeDragTarget.INFO, HomeDragTarget.UNINSTALL).withIndex()) {
            val row = targets.getChildAt(index)
            val bounds = android.graphics.Rect(0, 0, row.width, row.height)
            root.offsetDescendantRectToMyCoords(row, bounds)
            assertEquals(expected, targets.targetAt(root, bounds.exactCenterX(), bounds.exactCenterY()))
        }
        val paddedCornerX = targets.left.toFloat() + 1f
        val paddedCornerY = targets.top.toFloat() + 1f
        assertTrue(targets.containsPoint(root, paddedCornerX, paddedCornerY))
        assertNull(targets.targetAt(root, paddedCornerX, paddedCornerY))
        assertNull(targets.targetAt(root, 2f, 2f))
        targets.hide()
        assertFalse(targets.containsPoint(root, 240f, 700f))
        assertNull(targets.targetAt(root, 240f, 700f))
    }
}
