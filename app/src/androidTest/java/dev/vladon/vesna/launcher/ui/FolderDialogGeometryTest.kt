package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.settings.FolderMode
import dev.vladon.vesna.launcher.settings.FolderPreferences
import dev.vladon.vesna.launcher.settings.LauncherPalette
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.WorkspacePreferences
import dev.vladon.vesna.launcher.workspace.Folder
import dev.vladon.vesna.launcher.workspace.FolderPin
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class FolderDialogGeometryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun windowResizesForArtworkAndTextWithoutMovingAwayFromItsAnchor() = withFolderPreferences { preferences ->
        preferences.mode = FolderMode.WINDOW
        preferences.matchDesktopSize = false
        preferences.showLabels = true
        preferences.showName = true
        preferences.labelPercent = 100
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            lateinit var anchor: FrameLayout
            lateinit var artwork: View
            var dialog: FolderDialog? = null
            var home: FrameLayout? = null
            var oldDirection = View.LAYOUT_DIRECTION_INHERIT
            val launches = AtomicInteger()
            try {
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).close()
                    home = activity.findViewById(R.id.home_content)
                    oldDirection = requireNotNull(home).layoutDirection
                    val density = activity.resources.displayMetrics.density
                    fun dp(value: Int) = (value * density + .5f).toInt()
                    anchor = FrameLayout(activity).apply {
                        translationX = density / 2
                        translationY = density / 2
                    }
                    artwork = View(activity).apply { id = R.id.app_icon }
                    anchor.addView(artwork, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
                    requireNotNull(home).addView(anchor, FrameLayout.LayoutParams(dp(160), dp(180), Gravity.CENTER))
                }
                var normal125Row = 0
                for (fontScale in listOf(1f, 2f)) for (dock in listOf(false, true)) {
                    val label = if (fontScale == 1f) "Nova Settings" else "تطبيق عربي طويل للغاية للاختبار"
                    val folder = Folder(812345L, "", 0, exactX = .5f, exactY = 1.5f).let {
                        if (dock) it.copy(pageId = null) else it
                    }
                    val members = listOf(member(1, label), member(2, "Gmail"))
                    scenario.onActivity { activity ->
                        dialog?.dismiss()
                        requireNotNull(home).layoutDirection = if (fontScale == 1f) View.LAYOUT_DIRECTION_LTR else View.LAYOUT_DIRECTION_RTL
                        preferences.iconPercent = 100
                        dialog = openFolder(activity, scaledContext(activity, fontScale), anchor, folder, members,
                            onLaunch = { launches.incrementAndGet() })
                    }
                    var rowAt100 = 0
                    var widthAt100 = 0
                    for (percent in listOf(70, 100, 125, 200)) {
                        preferences.iconPercent = percent
                        scenario.onActivity { requireNotNull(dialog).refreshAppearance() }
                        await(scenario, "Folder did not settle at $percent% and font scale $fontScale") { _ ->
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                                ?: return@await false
                            val tile = grid.findViewHolderForAdapterPosition(0)?.itemView ?: return@await false
                            val image = tile.findViewById<ImageView>(R.id.app_icon)
                            val text = tile.findViewById<TextView>(R.id.app_label)
                            val base = grid.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size)
                            val expectedArtwork = minOf((base * percent / 100f + .5f).toInt(), tile.width - tile.paddingLeft - tile.paddingRight)
                            grid.isLaidOut && !grid.isLayoutRequested && text.layout != null && image.width == expectedArtwork &&
                                isAnchored(requireNotNull(dialog?.memberWindow).decorView, if (dock) artwork else anchor)
                        }
                        scenario.onActivity {
                            val window = requireNotNull(requireNotNull(dialog).memberWindow)
                            val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                            val manager = grid.layoutManager as FolderPageLayoutManager
                            val tile = requireNotNull(grid.findViewHolderForAdapterPosition(0)).itemView
                            assertTileFits(tile, label)
                            assertEquals(grid.paddingTop + grid.paddingBottom + manager.preferredRowHeight, grid.height)
                            if (percent == 100) {
                                rowAt100 = manager.preferredRowHeight
                                widthAt100 = grid.width
                            }
                            if (percent == 125) {
                                assertTrue(manager.preferredRowHeight > rowAt100)
                                assertTrue(grid.width > widthAt100)
                                if (fontScale == 1f) normal125Row = manager.preferredRowHeight
                                else assertTrue(manager.preferredRowHeight > normal125Row)
                            }
                            if (percent == 200) assertTrue(manager.preferredRowHeight > rowAt100)
                            if (fontScale == 1f && percent in listOf(100, 125)) {
                                val labelView = tile.findViewById<TextView>(R.id.app_label)
                                assertEquals(0, labelView.layout.getEllipsisCount(0))
                                assertTrue(labelView.textScaleX in 0.9f..1f)
                                if (percent == 125) assertEquals(1f, labelView.textScaleX, .001f)
                                val secondLabel = requireNotNull(grid.findViewHolderForAdapterPosition(1)).itemView.findViewById<TextView>(R.id.app_label)
                                assertEquals(0, secondLabel.layout.getEllipsisCount(0))
                                assertEquals(1f, secondLabel.textScaleX, .001f)
                                val density = grid.resources.displayMetrics.density
                                val cellWidth = (grid.width - grid.paddingLeft - grid.paddingRight) / 2f
                                val expectedWidth = if (percent == 100) 76f else 90f
                                val expectedHeight = if (percent == 100) 74f else 86f
                                assertTrue(abs(cellWidth - expectedWidth * density) <= 3f * density)
                                assertTrue(abs(manager.preferredRowHeight - expectedHeight * density) <= 3f * density)
                            }
                            assertEquals(fontScale, grid.resources.configuration.fontScale, .001f)
                            assertAnchored(window.decorView, if (dock) artwork else anchor)
                        }
                    }
                    if (fontScale == 1f && !dock) {
                        WorkspacePreferences(instrumentation.targetContext).iconScalePercent = 125
                        preferences.matchDesktopSize = true
                        scenario.onActivity { requireNotNull(dialog).refreshAppearance() }
                        await(scenario, "Folder did not match desktop icon size") {
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                                ?: return@await false
                            val tile = grid.findViewHolderForAdapterPosition(0)?.itemView ?: return@await false
                            val baseArtwork = grid.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size)
                            val manager = grid.layoutManager as FolderPageLayoutManager
                            tile.findViewById<ImageView>(R.id.app_icon).width == (baseArtwork * 1.25f + .5f).toInt() &&
                                manager.preferredRowHeight == normal125Row
                        }
                        preferences.matchDesktopSize = false
                        scenario.onActivity { requireNotNull(dialog).refreshAppearance() }
                        await(scenario, "Folder did not restore its icon size and anchor") {
                            val decor = dialog?.memberWindow?.decorView ?: return@await false
                            val grid = decor.findViewById<FolderGridView>(R.id.folder_list)
                            val tile = grid.findViewHolderForAdapterPosition(0)?.itemView ?: return@await false
                            val baseArtwork = grid.resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size)
                            tile.findViewById<ImageView>(R.id.app_icon).width == (baseArtwork * 2f + .5f).toInt() &&
                                isAnchored(decor, anchor)
                        }
                    }
                    if (fontScale == 2f && dock) {
                        val multilingualLabel = "$label ภาษาไทย हिन्दी"
                        val multilingualMembers = listOf(member(1, multilingualLabel), members[1])
                        scenario.onActivity {
                            requireNotNull(dialog).update(LauncherUiState(folders = mapOf(folder.id to folder), folderContents = mapOf(folder.id to multilingualMembers)))
                        }
                        await(scenario, "Multilingual label did not finish layout") {
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                                ?: return@await false
                            val tile = grid.findViewHolderForAdapterPosition(0)?.itemView ?: return@await false
                            val text = tile.findViewById<TextView>(R.id.app_label)
                            !grid.isLayoutRequested && !tile.isLayoutRequested && !text.isLayoutRequested &&
                                text.layout != null && text.text.toString() == multilingualLabel
                        }
                        scenario.onActivity {
                            val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                            assertTileFits(requireNotNull(grid.findViewHolderForAdapterPosition(0)).itemView, multilingualLabel)
                            requireNotNull(dialog).update(LauncherUiState(folders = mapOf(folder.id to folder), folderContents = mapOf(folder.id to members)))
                        }
                        await(scenario, "Original label and anchor were not restored") {
                            val decor = dialog?.memberWindow?.decorView ?: return@await false
                            val grid = decor.findViewById<FolderGridView>(R.id.folder_list)
                            val tile = grid.findViewHolderForAdapterPosition(0)?.itemView ?: return@await false
                            val text = tile.findViewById<TextView>(R.id.app_label)
                            !grid.isLayoutRequested && !tile.isLayoutRequested && !text.isLayoutRequested &&
                                text.layout != null && text.text.toString() == label && isAnchored(decor, artwork)
                        }
                        var compactHeight = 0
                        val expandedMembers = (1..20).map {
                            member(it.toLong(), if (it == 1) label else "تطبيق عربي طويل للغاية للاختبار $it")
                        }
                        scenario.onActivity {
                            val openDialog = requireNotNull(dialog)
                            compactHeight = requireNotNull(openDialog.memberWindow).decorView.height
                            openDialog.update(LauncherUiState(folders = mapOf(folder.id to folder), folderContents = mapOf(folder.id to expandedMembers)))
                        }
                        await(scenario, "Expanded folder did not resize and paginate") {
                            val decor = dialog?.memberWindow?.decorView ?: return@await false
                            val grid = decor.findViewById<FolderGridView>(R.id.folder_list)
                            val manager = grid.layoutManager as FolderPageLayoutManager
                            grid.adapter?.itemCount == 20 && manager.pageItems < 20 && decor.height > compactHeight &&
                                isAnchored(decor, artwork)
                        }
                        scenario.onActivity {
                            val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                            val manager = grid.layoutManager as FolderPageLayoutManager
                            grid.scrollToPosition(manager.pageItems)
                        }
                        await(scenario, "Expanded folder did not reach the next page") {
                            val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                            (grid.layoutManager as FolderPageLayoutManager).currentPageStart() > 0
                        }
                        scenario.onActivity {
                            requireNotNull(dialog).update(LauncherUiState(folders = mapOf(folder.id to folder), folderContents = mapOf(folder.id to members)))
                        }
                        await(scenario, "Folder did not return to its compact size") {
                            val decor = dialog?.memberWindow?.decorView ?: return@await false
                            val grid = decor.findViewById<FolderGridView>(R.id.folder_list)
                            grid.adapter?.itemCount == 2 && grid.findViewHolderForAdapterPosition(0) != null &&
                                decor.height == compactHeight && isAnchored(decor, artwork)
                        }
                    }
                    val launchesBefore = launches.get()
                    scenario.onActivity {
                        val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                        assertTrue(requireNotNull(grid.findViewHolderForAdapterPosition(0)).itemView.performClick())
                    }
                    assertEquals(launchesBefore + 1, launches.get())
                    scenario.onActivity { activity ->
                        val button = requireNotNull(requireNotNull(dialog).memberWindow).decorView
                            .findDescription(activity.getString(R.string.folder_options))
                        assertTrue(requireNotNull(button).performClick())
                    }
                    await(scenario, "Folder actions did not follow the resized options button") { activity ->
                        val popup = dialog?.actionsPopup ?: return@await false
                        val content = popup.contentView
                        val button = dialog?.memberWindow?.decorView?.findDescription(activity.getString(R.string.folder_options))
                            ?: return@await false
                        if (!content.isAttachedToWindow || !content.isLaidOut) return@await false
                        val position = IntArray(2)
                        val actual = IntArray(2)
                        val frame = Rect()
                        button.getLocationOnScreen(position)
                        content.getLocationOnScreen(actual)
                        button.getWindowVisibleDisplayFrame(frame)
                        val density = button.resources.displayMetrics.density
                        fun dp(value: Float) = (value * density + .5f).toInt()
                        val centerX = position[0] + button.paddingLeft + (button.width - button.paddingLeft - button.paddingRight) / 2
                        val desiredX = if (button.layoutDirection == View.LAYOUT_DIRECTION_RTL) centerX + dp(15.5f) - popup.width else centerX - dp(15.5f)
                        val expectedX = desiredX.coerceIn(frame.left + dp(8f), (frame.right - dp(8f) - popup.width).coerceAtLeast(frame.left + dp(8f)))
                        val desiredY = position[1] + button.height / 2 - dp(7.5f)
                        val expectedY = desiredY.coerceIn(frame.top + dp(8f), (frame.bottom - dp(8f) - popup.height).coerceAtLeast(frame.top + dp(8f)))
                        abs(actual[0] - expectedX) <= 1 && abs(actual[1] - expectedY) <= 1
                    }
                }
            } finally {
                scenario.onActivity {
                    dialog?.dismiss()
                    home?.layoutDirection = oldDirection
                    (anchor.parent as? ViewGroup)?.removeView(anchor)
                }
            }
        }
    }

    @Test
    fun labelFitResetsOnHolderReuseAndCellResize() {
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            val adapter = FolderContentsAdapter({}, { _, _ -> }, { _, _ -> }, { _, _ -> })
            val longLabel = "تطبيق عربي طويل للغاية للاختبار والتحقق من احتواء النص"
            lateinit var host: FrameLayout
            scenario.onActivity { activity ->
                adapter.submitList(listOf(member(1, "Nova Settings"), member(2, "Go"), member(3, longLabel)))
                host = FrameLayout(activity)
                activity.findViewById<FrameLayout>(R.id.home_content).addView(host)
            }
            try {
                for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                    var naturalWidth = 0f
                    var padding = 0
                    var cellWidth = 0
                    var textSize = 0f
                    lateinit var bind: (Int) -> Unit
                    scenario.onActivity { activity ->
                        val holder = adapter.onCreateViewHolder(RecyclerView(activity), 0)
                        adapter.onBindViewHolder(holder, 0)
                        val tile = holder.view
                        val label = holder.label
                        tile.layoutDirection = direction
                        naturalWidth = label.paint.measureText(label.text, 0, label.text.length)
                        padding = tile.paddingLeft + tile.paddingRight + label.compoundPaddingLeft + label.compoundPaddingRight
                        cellWidth = (naturalWidth * .95f).toInt() + padding
                        val cellHeight = (140 * activity.resources.displayMetrics.density + .5f).toInt()
                        textSize = label.textSize
                        bind = { position -> adapter.onBindViewHolder(holder, position) }
                        host.addView(tile, FrameLayout.LayoutParams(cellWidth, cellHeight, Gravity.CENTER))
                    }
                    await(scenario, "Initial label did not fit") {
                        val tile = host.getChildAt(0)
                        val label = tile.findViewById<TextView>(R.id.app_label)
                        tile.isAttachedToWindow && !tile.isLayoutRequested && !label.isLayoutRequested &&
                            label.layout != null && label.textScaleX >= .9f && label.textScaleX < 1f
                    }
                    scenario.onActivity {
                        val tile = host.getChildAt(0)
                        val label = tile.findViewById<TextView>(R.id.app_label)
                        assertTrue(label.paint.measureText(label.text, 0, label.text.length) <= cellWidth - padding)
                        assertEquals(textSize, label.textSize, .001f)
                        assertEquals("Nova Settings (work)", tile.contentDescription.toString())
                        bind(1)
                    }
                    await(scenario, "Short label did not settle") {
                        val tile = host.getChildAt(0)
                        val label = tile.findViewById<TextView>(R.id.app_label)
                        label.text.toString() == "Go" && label.layout != null && !tile.isLayoutRequested && !label.isLayoutRequested
                    }
                    scenario.onActivity {
                        val tile = host.getChildAt(0)
                        val label = tile.findViewById<TextView>(R.id.app_label)
                        assertEquals(1f, label.textScaleX, .001f)
                        assertEquals("Go (work)", tile.contentDescription.toString())
                        bind(2)
                    }
                    await(scenario, "Long label did not settle") {
                        val tile = host.getChildAt(0)
                        val label = tile.findViewById<TextView>(R.id.app_label)
                        label.text.toString() == longLabel && label.layout != null && !tile.isLayoutRequested && !label.isLayoutRequested
                    }
                    val wideWidth = naturalWidth.toInt() + padding + 2
                    scenario.onActivity {
                        val tile = host.getChildAt(0)
                        val label = tile.findViewById<TextView>(R.id.app_label)
                        assertEquals(1f, label.textScaleX, .001f)
                        assertTrue(label.layout.getEllipsisCount(0) > 0)
                        assertEquals("$longLabel (work)", tile.contentDescription.toString())
                        bind(0)
                        tile.layoutParams = (tile.layoutParams as FrameLayout.LayoutParams).apply { width = wideWidth }
                    }
                    await(scenario, "Resized label did not settle") {
                        val tile = host.getChildAt(0)
                        val label = tile.findViewById<TextView>(R.id.app_label)
                        tile.width == wideWidth && label.layout != null && !tile.isLayoutRequested && !label.isLayoutRequested
                    }
                    scenario.onActivity {
                        val tile = host.getChildAt(0)
                        val label = tile.findViewById<TextView>(R.id.app_label)
                        assertEquals(1f, label.textScaleX, .001f)
                        assertEquals(0, label.layout.getEllipsisCount(0))
                        host.removeView(tile)
                    }
                }
            } finally {
                scenario.onActivity { (host.parent as? ViewGroup)?.removeView(host) }
            }
        }
    }

    @Test
    fun windowGridTracksMembershipAndRowPitchAcrossRotationAndRtl() = withFolderPreferences { preferences ->
        preferences.mode = FolderMode.WINDOW
        preferences.matchDesktopSize = false
        preferences.iconPercent = 125
        preferences.showLabels = true
        preferences.showName = true
        preferences.labelPercent = 100
        preferences.horizontalPaging = true
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            var previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            var home: FrameLayout? = null
            var oldDirection = View.LAYOUT_DIRECTION_INHERIT
            var anchor: View? = null
            var dialog: FolderDialog? = null
            try {
                scenario.onActivity { activity ->
                    previousOrientation = activity.requestedOrientation
                }
                val orientations = listOf(
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to Configuration.ORIENTATION_PORTRAIT,
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to Configuration.ORIENTATION_LANDSCAPE,
                )
                val labels = listOf("Gmail", "Nova Settings", "Calendar", "Camera", "Chrome", "Calendar", "Camera", "Chrome", "Clock", "Clock")
                val folder = Folder(812349L, "Folder", 0)
                for ((requested, expected) in orientations) {
                    scenario.onActivity { it.requestedOrientation = requested }
                    await(scenario, "Home did not settle after rotation to $expected") { activity ->
                        if (activity.resources.configuration.orientation != expected) return@await false
                        val currentHome = activity.findViewById<FrameLayout>(R.id.home_content)
                        if (home !== currentHome) {
                            home?.layoutDirection = oldDirection
                            home = currentHome
                            oldDirection = currentHome.layoutDirection
                            activity.findViewById<DrawerView>(R.id.drawer).close()
                        }
                        if (anchor?.parent !== currentHome) {
                            anchor?.let { (it.parent as? ViewGroup)?.removeView(it) }
                            val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                            anchor = View(activity).also {
                                currentHome.addView(it, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
                            }
                            return@await false
                        }
                        val currentAnchor = requireNotNull(anchor)
                        currentHome.isAttachedToWindow && currentHome.isLaidOut && !currentHome.isLayoutRequested &&
                            currentAnchor.isAttachedToWindow && currentAnchor.isLaidOut &&
                            !currentAnchor.isLayoutRequested && currentAnchor.isShown
                    }
                    for (direction in listOf(View.LAYOUT_DIRECTION_LTR, View.LAYOUT_DIRECTION_RTL)) {
                        scenario.onActivity { requireNotNull(home).layoutDirection = direction }
                        for (fontScale in listOf(1f, 2f)) {
                            val allMembers = labels.mapIndexed { index, label ->
                                val serial = if (labels.indexOf(label) == index) 0L else 42L
                                FolderPin(index.toLong() + 1, LauncherApp(
                                    AppKey("fixture.geometry.${labels.indexOf(label) + 1}", "Main", serial), label,
                                    ColorDrawable(Color.RED), badgedLabel = if (serial == 0L) label else "$label (work)",
                                ))
                            }
                            var launchedKey: AppKey? = null
                            scenario.onActivity { activity ->
                                dialog = openFolder(activity, scaledContext(activity, fontScale), requireNotNull(anchor), folder, allMembers.take(2),
                                    onLaunch = { launchedKey = it.key })
                            }
                            await(scenario, "Folder grid did not attach and lay out") {
                                val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                                grid != null && grid.isAttachedToWindow && grid.isLaidOut && !grid.isLayoutRequested &&
                                    !grid.hasPendingAdapterUpdates() && grid.adapter?.itemCount == 2
                            }
                            var maxColumns = 1
                            scenario.onActivity { activity ->
                                val resources = activity.resources
                                val density = resources.displayMetrics.density
                                val artworkWidth = (resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size) * 1.25f + .5f).toInt()
                                val cellWidth = maxOf(48f * density, resources.getDimension(R.dimen.folder_grid_cell_extra_width) + artworkWidth + resources.getDimension(R.dimen.app_icon_tile_padding) * 2 * 1.25f)
                                maxColumns = ((requireNotNull(home).width - 16f * density) / cellWidth)
                                    .toInt().coerceIn(1, MAX_APP_GRID_COLUMNS)
                            }
                            var twoMemberArtworkBaseline: List<Pair<Int, Int>>? = null
                            val counts = listOf(2, 3, 4, 5, 9, 10, 2)
                            for (count in counts) {
                                val members = if (count == 10) allMembers.drop(2) + allMembers.take(2) else allMembers.take(count)
                                val desiredColumns = when (count) { 5, 9 -> 3; 10 -> 4; else -> 2 }
                                val columns = minOf(desiredColumns, maxColumns)
                                val expectedRows = ((count - 1) / columns + 1).coerceAtMost(FolderPageLayoutManager.MAX_PAGE_ROWS)
                                scenario.onActivity {
                                    val openDialog = requireNotNull(dialog)
                                    openDialog.update(LauncherUiState(folders = mapOf(folder.id to folder), folderContents = mapOf(folder.id to members)))
                                    requireNotNull(openDialog.memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list).scrollToPosition(0)
                                }
                                var snapshot = "No poll completed"
                                try {
                                    await(scenario, "Folder grid did not settle for $count members") { activity ->
                                        fun geometry(view: View?): String {
                                            if (view == null) return "missing"
                                            val location = IntArray(2)
                                            view.getLocationOnScreen(location)
                                            return "(${location[0]},${location[1]}) ${view.width}x${view.height}"
                                        }
                                        val currentAnchor = anchor
                                        val decor = dialog?.memberWindow?.decorView
                                        val attrs = dialog?.memberWindow?.attributes
                                        val root = currentAnchor?.rootView
                                        val rootInsets = root?.let { ViewCompat.getRootWindowInsets(it) }
                                        val bars = rootInsets?.getInsets(WindowInsetsCompat.Type.systemBars())
                                        val cutout = rootInsets?.getInsets(WindowInsetsCompat.Type.displayCutout())
                                        val base = "orientation=${activity.resources.configuration.orientation}, " +
                                            "homeCurrent=${home === activity.findViewById<FrameLayout>(R.id.home_content)}, " +
                                            "homeAttached=${home?.isAttachedToWindow}, anchorAttached=${currentAnchor?.isAttachedToWindow}, " +
                                            "anchorShown=${currentAnchor?.isShown}, anchorLaidOut=${currentAnchor?.isLaidOut}, " +
                                            "anchorLayoutRequested=${currentAnchor?.isLayoutRequested}, anchorInHome=${currentAnchor != null && currentAnchor.parent === home}, " +
                                            "anchor=${geometry(currentAnchor)}, rootBounds=${geometry(root)}, systemBars=$bars, displayCutout=$cutout, " +
                                            "windowX=${attrs?.x}, windowY=${attrs?.y}, windowGravity=${attrs?.gravity}, " +
                                            "decorAttached=${decor?.isAttachedToWindow}, decor=${geometry(decor)}"
                                        val grid = decor?.findViewById<FolderGridView>(R.id.folder_list)
                                        if (grid == null) {
                                            snapshot = "$base, ${if (decor == null) "window/decor missing" else "grid missing"}"
                                            return@await false
                                        }
                                        val manager = grid.layoutManager as FolderPageLayoutManager
                                        val anchored = decor != null && currentAnchor != null && isAnchored(decor, currentAnchor)
                                        val frame = Rect()
                                        currentAnchor?.getWindowVisibleDisplayFrame(frame)
                                        val tileIssues = (0 until minOf(count, manager.pageItems)).mapNotNull { position ->
                                            val tile = grid.findViewHolderForAdapterPosition(position)?.itemView
                                            val text = tile?.findViewById<TextView>(R.id.app_label)
                                            val issues = mutableListOf<String>()
                                            if (tile == null) issues.add("tile missing") else {
                                                if (!tile.isLaidOut) issues.add("tile not laid out")
                                                if (tile.isLayoutRequested) issues.add("tile layout requested")
                                                if (text == null) issues.add("label missing") else {
                                                    if (!text.isLaidOut) issues.add("label not laid out")
                                                    if (text.isLayoutRequested) issues.add("label layout requested")
                                                    if (text.layout == null) issues.add("text layout missing")
                                                }
                                            }
                                            if (issues.isEmpty()) null else "$position: ${issues.joinToString()}"
                                        }
                                        snapshot = "$base, grid=${geometry(grid)}, gridAttached=${grid.isAttachedToWindow}, " +
                                            "gridLaidOut=${grid.isLaidOut}, gridLayoutRequested=${grid.isLayoutRequested}, " +
                                            "pendingUpdates=${grid.hasPendingAdapterUpdates()}, scrollState=${grid.scrollState}, " +
                                            "animatorRunning=${grid.itemAnimator?.isRunning}, adapterCount=${grid.adapter?.itemCount}, " +
                                            "pageStart=${manager.currentPageStart()}, viewportColumns=${manager.viewportColumns}, " +
                                            "preferredRowHeight=${manager.preferredRowHeight}, pageItems=${manager.pageItems}, " +
                                            "expectedColumns=$columns, expectedRows=$expectedRows, anchored=$anchored, frame=$frame, " +
                                            "layoutDirection=${grid.layoutDirection}, paddingLeft=${grid.paddingLeft}, paddingTop=${grid.paddingTop}, " +
                                            "paddingRight=${grid.paddingRight}, paddingBottom=${grid.paddingBottom}, tileIssues=$tileIssues"
                                        grid.isAttachedToWindow && grid.isLaidOut && !grid.isLayoutRequested && !grid.hasPendingAdapterUpdates() &&
                                            grid.scrollState == RecyclerView.SCROLL_STATE_IDLE && grid.itemAnimator?.isRunning != true &&
                                            grid.adapter?.itemCount == count && manager.currentPageStart() == 0 &&
                                            manager.viewportColumns == columns && manager.pageItems in columns..(columns * expectedRows) &&
                                            manager.pageItems % columns == 0 &&
                                            anchored &&
                                            (0 until minOf(count, manager.pageItems)).all { position ->
                                                val tile = grid.findViewHolderForAdapterPosition(position)?.itemView
                                                val text = tile?.findViewById<TextView>(R.id.app_label)
                                                tile != null && tile.isLaidOut && !tile.isLayoutRequested &&
                                                    text != null && !text.isLayoutRequested && text.layout != null
                                            }
                                    }
                                } catch (error: AssertionError) {
                                    throw AssertionError("Folder grid wait failed: requestedOrientation=$requested, direction=$direction, " +
                                        "fontScale=$fontScale, count=$count, snapshot=$snapshot", error)
                                }
                                var needsLastPage = false
                                scenario.onActivity {
                                    val decor = requireNotNull(requireNotNull(dialog).memberWindow).decorView
                                    val grid = decor.findViewById<FolderGridView>(R.id.folder_list)
                                    val manager = grid.layoutManager as FolderPageLayoutManager
                                    needsLastPage = count > manager.pageItems
                                    val tiles = (0 until minOf(count, manager.pageItems)).map { position ->
                                        requireNotNull(grid.findViewHolderForAdapterPosition(position)).itemView
                                    }
                                    if (count == 2) {
                                        val sizes = tiles.map { tile ->
                                            val image = tile.findViewById<ImageView>(R.id.app_icon)
                                            assertTrue(image.width > 0 && image.height > 0)
                                            image.width to image.height
                                        }
                                        val baseline = twoMemberArtworkBaseline
                                        if (baseline == null) twoMemberArtworkBaseline = sizes
                                        else assertEquals(baseline, sizes)
                                    }
                                    val rows = tiles.map { it.top }.distinct().sorted()
                                    assertEquals(direction, grid.layoutDirection)
                                    assertEquals((tiles.size - 1) / columns + 1, rows.size)
                                    tiles.forEachIndexed { index, tile ->
                                        assertTileFits(tile, members[index].app.label, members[index].app.accessibilityLabel)
                                        assertTrue(tile.left >= grid.paddingLeft && tile.right <= grid.width - grid.paddingRight &&
                                            tile.top >= grid.paddingTop && tile.bottom <= grid.height - grid.paddingBottom)
                                        assertEquals(rows[index / columns], tile.top)
                                        if (index % columns != 0) {
                                            val previous = tiles[index - 1]
                                            if (grid.layoutDirection == View.LAYOUT_DIRECTION_RTL) assertTrue(tile.right <= previous.left)
                                            else assertTrue(tile.left >= previous.right)
                                        }
                                    }
                                    if (count == 10 && tiles.size > 5) {
                                        launchedKey = null
                                        assertTrue(tiles[2].performClick())
                                        val firstKey = requireNotNull(launchedKey)
                                        launchedKey = null
                                        assertTrue(tiles[5].performClick())
                                        val secondKey = requireNotNull(launchedKey)
                                        assertEquals(firstKey.packageName, secondKey.packageName)
                                        assertEquals(0L, firstKey.userSerial)
                                        assertEquals(42L, secondKey.userSerial)
                                    }
                                    for (row in 1 until rows.size) {
                                        assertTrue(tiles.filter { it.top == rows[row - 1] }.maxOf { it.bottom } <= rows[row])
                                    }
                                    if (fontScale == 1f && tiles.size > 1) {
                                        assertEquals(0, tiles[1].findViewById<TextView>(R.id.app_label).layout.getEllipsisCount(0))
                                    }
                                    val density = grid.resources.displayMetrics.density
                                    val gridLocation = IntArray(2)
                                    grid.getLocationOnScreen(gridLocation)
                                    val artworkYs = rows.map { row ->
                                        val location = IntArray(2)
                                        tiles.first { it.top == row }.findViewById<ImageView>(R.id.app_icon).getLocationOnScreen(location)
                                        location[1]
                                    }
                                    val availableRowHeight = (grid.height - grid.paddingTop - grid.paddingBottom -
                                        (rows.size - 1) * (10 * density + .5f).toInt()) / rows.size
                                    if (availableRowHeight >= manager.preferredRowHeight) {
                                        assertTrue(abs(artworkYs.first() - gridLocation[1] - grid.paddingTop - (3 * density + .5f).toInt()) <= 1)
                                        if (count == 2 && columns == 2) {
                                            assertEquals(grid.paddingTop + grid.paddingBottom + manager.preferredRowHeight, grid.height)
                                        }
                                    }
                                    val uncappedHeight = grid.paddingTop + grid.paddingBottom + expectedRows * manager.preferredRowHeight + (expectedRows - 1) * (10 * density + .5f).toInt()
                                    if (grid.height >= uncappedHeight - 1) {
                                        val expectedPitch = manager.preferredRowHeight + (10 * density + .5f).toInt()
                                        for (row in 1 until artworkYs.size) {
                                            assertTrue(abs((artworkYs[row] - artworkYs[row - 1]) - expectedPitch) <= 2)
                                        }
                                    }
                                    val contentWidth = grid.width - grid.paddingLeft - grid.paddingRight
                                    val expectedContentWidth = minOf((if (columns == 1) 96f else columns * 90f) * density, requireNotNull(home).width - 16f * density)
                                    assertTrue(abs(contentWidth - expectedContentWidth) <= columns * 3f * density)
                                    assertEquals(columns, manager.viewportColumns)
                                    assertTrue(isAnchored(decor, requireNotNull(anchor)))
                                }
                                if (needsLastPage) {
                                    scenario.onActivity {
                                        requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list).scrollToPosition(count - 1)
                                    }
                                    await(scenario, "Last member did not settle for $count members") {
                                        val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                                            ?: return@await false
                                        val tile = grid.findViewHolderForAdapterPosition(count - 1)?.itemView
                                        val label = tile?.findViewById<TextView>(R.id.app_label)
                                        return@await !grid.isLayoutRequested && !grid.hasPendingAdapterUpdates() &&
                                            grid.scrollState == RecyclerView.SCROLL_STATE_IDLE &&
                                            tile != null && tile.isLaidOut && !tile.isLayoutRequested &&
                                            label != null && !label.isLayoutRequested && label.layout != null
                                    }
                                    scenario.onActivity {
                                        val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                                        val tile = requireNotNull(grid.findViewHolderForAdapterPosition(count - 1)).itemView
                                        assertTileFits(tile, members[count - 1].app.label, members[count - 1].app.accessibilityLabel)
                                    }
                                }
                            }
                            scenario.onActivity { activity ->
                                requireNotNull(dialog).dismiss()
                                dialog = null
                                dialog = openFolder(activity, scaledContext(activity, fontScale), requireNotNull(anchor), folder, allMembers.take(2),
                                    onLaunch = { launchedKey = it.key })
                            }
                            await(scenario, "Reopened two-member folder did not settle") {
                                val decor = dialog?.memberWindow?.decorView ?: return@await false
                                val grid = decor.findViewById<FolderGridView>(R.id.folder_list) ?: return@await false
                                val manager = grid.layoutManager as FolderPageLayoutManager
                                grid.isAttachedToWindow && grid.isLaidOut && !grid.isLayoutRequested &&
                                    !grid.hasPendingAdapterUpdates() && grid.adapter?.itemCount == 2 &&
                                    grid.scrollState == RecyclerView.SCROLL_STATE_IDLE && grid.itemAnimator?.isRunning != true &&
                                    manager.currentPageStart() == 0 && isAnchored(decor, requireNotNull(anchor)) &&
                                    (0 until minOf(2, manager.pageItems)).all { position ->
                                        val tile = grid.findViewHolderForAdapterPosition(position)?.itemView ?: return@all false
                                        val image = tile.findViewById<ImageView>(R.id.app_icon) ?: return@all false
                                        val text = tile.findViewById<TextView>(R.id.app_label) ?: return@all false
                                        tile.isLaidOut && !tile.isLayoutRequested && image.isLaidOut && !image.isLayoutRequested &&
                                            text.isLaidOut && !text.isLayoutRequested && text.layout != null
                                    }
                            }
                            scenario.onActivity {
                                val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                                val manager = grid.layoutManager as FolderPageLayoutManager
                                val sizes = (0 until minOf(2, manager.pageItems)).map { position ->
                                    val tile = requireNotNull(grid.findViewHolderForAdapterPosition(position)).itemView
                                    assertTileFits(tile, labels[position], allMembers[position].app.accessibilityLabel)
                                    val image = tile.findViewById<ImageView>(R.id.app_icon)
                                    assertTrue(image.width > 0 && image.height > 0)
                                    image.width to image.height
                                }
                                assertEquals(requireNotNull(twoMemberArtworkBaseline), sizes)
                            }
                            val expanded = (1..20).map { member(it.toLong(), "Application $it") }
                            scenario.onActivity {
                                requireNotNull(dialog).update(LauncherUiState(folders = mapOf(folder.id to folder), folderContents = mapOf(folder.id to expanded)))
                            }
                            await(scenario, "Expanded folder did not paginate") {
                                val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                                    ?: return@await false
                                grid.adapter?.itemCount == 20 && !grid.isLayoutRequested && !grid.hasPendingAdapterUpdates() &&
                                    grid.scrollState == RecyclerView.SCROLL_STATE_IDLE && grid.itemAnimator?.isRunning != true &&
                                    (grid.layoutManager as FolderPageLayoutManager).pageItems < 20
                            }
                            scenario.onActivity {
                                if (expected == Configuration.ORIENTATION_LANDSCAPE && fontScale == 2f) {
                                    val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                                    val manager = grid.layoutManager as FolderPageLayoutManager
                                    val gap = (10 * grid.resources.displayMetrics.density + .5f).toInt()
                                    val frame = Rect()
                                    grid.getWindowVisibleDisplayFrame(frame)
                                    val uncappedHeight = grid.paddingTop + grid.paddingBottom + 4 * manager.preferredRowHeight + 3 * gap
                                    assertTrue(grid.height <= frame.height())
                                    if (uncappedHeight > frame.height()) {
                                        assertTrue(grid.height < uncappedHeight)
                                    }
                                }
                            }
                            scenario.onActivity {
                                requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list).scrollToPosition(19)
                            }
                            await(scenario, "Last folder page did not settle") {
                                val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                                    ?: return@await false
                                val tile = grid.findViewHolderForAdapterPosition(19)?.itemView
                                !grid.isLayoutRequested && !grid.hasPendingAdapterUpdates() &&
                                    grid.scrollState == RecyclerView.SCROLL_STATE_IDLE && grid.itemAnimator?.isRunning != true &&
                                    (grid.layoutManager as FolderPageLayoutManager).currentPageStart() > 0 &&
                                    tile != null && !tile.isLayoutRequested && tile.findViewById<TextView>(R.id.app_label).layout != null
                            }
                            scenario.onActivity {
                                val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                                val tile = requireNotNull(grid.findViewHolderForAdapterPosition(19)).itemView
                                assertTileFits(tile, "Application 20")
                                val visible = Rect()
                                assertTrue(tile.getGlobalVisibleRect(visible))
                                assertEquals(tile.width, visible.width())
                                assertEquals(tile.height, visible.height())
                                requireNotNull(dialog).dismiss()
                                dialog = null
                            }
                        }
                    }
                }
            } finally {
                scenario.onActivity { activity ->
                    try {
                        dialog?.dismiss()
                    } finally {
                        try {
                            home?.layoutDirection = oldDirection
                            anchor?.let { view -> (view.parent as? ViewGroup)?.removeView(view) }
                        } finally {
                            activity.requestedOrientation = previousOrientation
                        }
                    }
                }
            }
        }
    }

    @Test
    fun windowClampsWorkspaceAndDockAnchorsAtScreenEdges() = withFolderPreferences { preferences ->
        preferences.mode = FolderMode.WINDOW
        preferences.matchDesktopSize = false
        preferences.showLabels = true
        preferences.showName = true
        preferences.labelPercent = 150
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            var previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            var home: FrameLayout? = null
            var anchor: FrameLayout? = null
            var artwork: View? = null
            var dialog: FolderDialog? = null
            var oldDirection = View.LAYOUT_DIRECTION_INHERIT
            try {
                scenario.onActivity { previousOrientation = it.requestedOrientation }
                data class Corner(val right: Boolean, val bottom: Boolean, val rtl: Boolean, val dock: Boolean, val percent: Int)
                val cases = listOf(
                    Corner(false, false, false, false, 100),
                    Corner(true, true, false, true, 125),
                    Corner(true, true, true, false, 125),
                    Corner(false, false, true, true, 100),
                )
                val labels = listOf("First application", "Second application", "Third application", "Fourth application", "Fifth application")
                val members = labels.mapIndexed { index, label -> member(index.toLong() + 1, label) }
                val orientations = listOf(
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to Configuration.ORIENTATION_PORTRAIT,
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to Configuration.ORIENTATION_LANDSCAPE,
                )
                for ((requested, expected) in orientations) {
                    scenario.onActivity { it.requestedOrientation = requested }
                    await(scenario, "Corner fixture did not settle after rotation to $expected") { activity ->
                        if (activity.resources.configuration.orientation != expected) return@await false
                        val currentHome = activity.findViewById<FrameLayout>(R.id.home_content)
                        if (home !== currentHome) {
                            home?.layoutDirection = oldDirection
                            anchor?.let { (it.parent as? ViewGroup)?.removeView(it) }
                            anchor = null
                            artwork = null
                            home = currentHome
                            oldDirection = currentHome.layoutDirection
                            activity.findViewById<DrawerView>(R.id.drawer).close()
                        }
                        if (anchor?.parent !== currentHome) {
                            anchor?.let { (it.parent as? ViewGroup)?.removeView(it) }
                            val density = activity.resources.displayMetrics.density
                            fun dp(value: Int) = (value * density + .5f).toInt()
                            val fixture = FrameLayout(activity)
                            val icon = View(activity).apply { id = R.id.app_icon }
                            fixture.addView(icon, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
                            currentHome.addView(fixture, FrameLayout.LayoutParams(dp(96), dp(120)))
                            anchor = fixture
                            artwork = icon
                            return@await false
                        }
                        val fixture = requireNotNull(anchor)
                        val icon = requireNotNull(artwork)
                        currentHome.isAttachedToWindow && currentHome.isLaidOut && !currentHome.isLayoutRequested &&
                            fixture.isAttachedToWindow && fixture.isLaidOut && !fixture.isLayoutRequested && fixture.isShown &&
                            icon.isAttachedToWindow && icon.isLaidOut && !icon.isLayoutRequested
                    }
                    for (corner in cases) {
                        preferences.iconPercent = corner.percent
                        var expectedColumns = 1
                        scenario.onActivity { activity ->
                            val resources = activity.resources
                            val density = resources.displayMetrics.density
                            val artworkWidth = (resources.getDimensionPixelSize(R.dimen.app_icon_artwork_size) * corner.percent / 100f + .5f).toInt()
                            val cellWidth = maxOf(48f * density, resources.getDimension(R.dimen.folder_grid_cell_extra_width) + artworkWidth + resources.getDimension(R.dimen.app_icon_tile_padding) * 2 * (corner.percent / 100f))
                            val availableWidth = (requireNotNull(home).width - 16f * density).coerceAtLeast(1f)
                            expectedColumns = minOf(3, (availableWidth / cellWidth).toInt().coerceIn(1, MAX_APP_GRID_COLUMNS))
                            dialog?.dismiss()
                            dialog = null
                            requireNotNull(home).layoutDirection = if (corner.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                            fun dp(value: Int) = (value * density + .5f).toInt()
                            requireNotNull(anchor).layoutParams = FrameLayout.LayoutParams(
                                dp(96), dp(120),
                                (if (corner.right) Gravity.RIGHT else Gravity.LEFT) or (if (corner.bottom) Gravity.BOTTOM else Gravity.TOP),
                            ).apply {
                                if (corner.right) rightMargin = -dp(64) else leftMargin = -dp(64)
                                if (corner.bottom) bottomMargin = -dp(64) else topMargin = -dp(64)
                            }
                        }
                        await(scenario, "Corner anchor did not lay out") {
                            val view = requireNotNull(anchor)
                            view.isLaidOut && !view.isLayoutRequested && !requireNotNull(home).isLayoutRequested
                        }
                        scenario.onActivity { activity ->
                            val workspace = Folder(812348L, "Folder", 0)
                            val folder = if (corner.dock) workspace.copy(pageId = null) else workspace
                            dialog = openFolder(activity, scaledContext(activity, 2f), requireNotNull(anchor), folder, members)
                        }
                        await(scenario, "Corner folder did not settle at its anchor: expected=$expected, corner=$corner") {
                            val decor = dialog?.memberWindow?.decorView ?: return@await false
                            val grid = decor.findViewById<FolderGridView>(R.id.folder_list) ?: return@await false
                            val manager = grid.layoutManager as FolderPageLayoutManager
                            return@await !grid.isLayoutRequested && !grid.hasPendingAdapterUpdates() &&
                                grid.scrollState == RecyclerView.SCROLL_STATE_IDLE && grid.itemAnimator?.isRunning != true &&
                                manager.viewportColumns == expectedColumns && manager.pageItems >= expectedColumns &&
                                (0 until minOf(labels.size, manager.pageItems)).all { position ->
                                    val tile = grid.findViewHolderForAdapterPosition(position)?.itemView
                                    val text = tile?.findViewById<TextView>(R.id.app_label)
                                    tile != null && tile.isLaidOut && !tile.isLayoutRequested &&
                                        text != null && !text.isLayoutRequested && text.layout != null
                                } && isAnchored(decor, if (corner.dock) requireNotNull(artwork) else requireNotNull(anchor))
                        }
                        var needsLastPage = false
                        scenario.onActivity {
                            val decor = requireNotNull(requireNotNull(dialog).memberWindow).decorView
                            val grid = decor.findViewById<FolderGridView>(R.id.folder_list)
                            val manager = grid.layoutManager as FolderPageLayoutManager
                            needsLastPage = manager.pageItems < labels.size
                            for (index in 0 until minOf(labels.size, manager.pageItems)) {
                                assertTileFits(requireNotNull(grid.findViewHolderForAdapterPosition(index)).itemView, labels[index])
                            }
                            val target = if (corner.dock) requireNotNull(artwork) else requireNotNull(anchor)
                            val frame = safeVisibleFrame(target)
                            val location = IntArray(2)
                            decor.getLocationOnScreen(location)
                            val margin = (8 * target.resources.displayMetrics.density + .5f).toInt()
                            val expectedX = if (corner.right) frame.right - margin - decor.width else frame.left + margin
                            val expectedY = if (corner.bottom) frame.bottom - margin - decor.height else frame.top + margin
                            assertTrue("Window must clamp to the horizontal frame edge", abs(location[0] - expectedX) <= 1)
                            assertTrue("Window must clamp to the vertical frame edge", abs(location[1] - expectedY) <= 1)
                        }
                        if (needsLastPage) {
                            scenario.onActivity {
                                requireNotNull(requireNotNull(dialog).memberWindow).decorView
                                    .findViewById<FolderGridView>(R.id.folder_list).scrollToPosition(labels.lastIndex)
                            }
                            await(scenario, "Last corner folder member did not lay out") {
                                val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                                    ?: return@await false
                                val tile = grid.findViewHolderForAdapterPosition(labels.lastIndex)?.itemView
                                val text = tile?.findViewById<TextView>(R.id.app_label)
                                return@await !grid.isLayoutRequested && !grid.hasPendingAdapterUpdates() &&
                                    tile != null && tile.isLaidOut && !tile.isLayoutRequested &&
                                    text != null && !text.isLayoutRequested && text.layout != null
                            }
                            scenario.onActivity {
                                val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                                assertTileFits(requireNotNull(grid.findViewHolderForAdapterPosition(labels.lastIndex)).itemView, labels.last())
                            }
                        }
                        scenario.onActivity {
                            requireNotNull(dialog).dismiss()
                            dialog = null
                        }
                    }
                }
            } finally {
                scenario.onActivity { activity ->
                    try {
                        dialog?.dismiss()
                    } finally {
                        try {
                            home?.layoutDirection = oldDirection
                            anchor?.let { view -> (view.parent as? ViewGroup)?.removeView(view) }
                        } finally {
                            activity.requestedOrientation = previousOrientation
                        }
                    }
                }
            }
        }
    }

    @Test
    fun narrowWindowKeepsNameAndOptionsAsFullTouchTargets() = withFolderPreferences { preferences ->
        preferences.mode = FolderMode.WINDOW
        preferences.matchDesktopSize = false
        preferences.iconPercent = 125
        preferences.showLabels = true
        preferences.showName = true
        val automation = instrumentation.uiAutomation
        val originalFlags = automation.serviceInfo.flags
        try {
            val info = automation.serviceInfo
            info.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            automation.serviceInfo = info
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                var host: FrameLayout? = null
                var anchor: View? = null
                var dialog: FolderDialog? = null
                try {
                    scenario.onActivity { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).close()
                        val density = activity.resources.displayMetrics.density
                        fun dp(value: Int) = (value * density + .5f).toInt()
                        host = FrameLayout(activity)
                        anchor = View(activity)
                        requireNotNull(host).addView(anchor, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
                        activity.findViewById<FrameLayout>(R.id.home_content).addView(
                            host, FrameLayout.LayoutParams(dp(112), dp(112), Gravity.CENTER)
                        )
                    }
                    await(scenario, "Narrow host did not lay out") { host?.isLaidOut == true }
                    scenario.onActivity { activity ->
                        dialog = openFolder(activity, scaledContext(activity, 2f), requireNotNull(anchor),
                            Folder(812347L, "Folder", 0), listOf(member(1, "First"), member(2, "Second")),
                            parent = requireNotNull(host))
                    }
                    await(scenario, "Narrow folder did not lay out") {
                        val decor = dialog?.memberWindow?.decorView ?: return@await false
                        val grid = decor.findViewById<FolderGridView>(R.id.folder_list)
                        val manager = grid?.layoutManager as? FolderPageLayoutManager
                        val tile = grid?.findViewHolderForAdapterPosition(0)?.itemView
                        val label = tile?.findViewById<TextView>(R.id.app_label)
                        val secondTile = grid?.findViewHolderForAdapterPosition(1)?.itemView
                        val secondLabel = secondTile?.findViewById<TextView>(R.id.app_label)
                        decor.isLaidOut && grid != null && grid.isLaidOut && !grid.isLayoutRequested &&
                            !grid.hasPendingAdapterUpdates() && grid.adapter?.itemCount == 2 &&
                            manager != null && manager.viewportColumns == 1 && tile != null && tile.isLaidOut &&
                            !tile.isLayoutRequested && label != null && !label.isLayoutRequested && label.layout != null &&
                            (manager.pageItems < 2 || (secondTile != null && secondTile.isLaidOut &&
                                !secondTile.isLayoutRequested && secondLabel != null && secondLabel.isLaidOut &&
                                !secondLabel.isLayoutRequested && secondLabel.layout != null))
                    }
                    var secondNeedsScroll = false
                    scenario.onActivity {
                        val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                        assertTileFits(requireNotNull(grid.findViewHolderForAdapterPosition(0)).itemView, "First")
                        val manager = grid.layoutManager as FolderPageLayoutManager
                        if (1 in manager.currentPageStart() until manager.currentPageStart() + manager.pageItems) {
                            assertTileFits(requireNotNull(grid.findViewHolderForAdapterPosition(1)).itemView, "Second")
                        } else {
                            secondNeedsScroll = true
                            grid.scrollToPosition(1)
                        }
                    }
                    if (secondNeedsScroll) {
                        await(scenario, "Second folder member did not lay out") {
                            val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                                ?: return@await false
                            val tile = grid.findViewHolderForAdapterPosition(1)?.itemView
                            val label = tile?.findViewById<TextView>(R.id.app_label)
                            !grid.isLayoutRequested && !grid.hasPendingAdapterUpdates() &&
                                tile != null && tile.isLaidOut && !tile.isLayoutRequested &&
                                label != null && !label.isLayoutRequested && label.layout != null
                        }
                        scenario.onActivity {
                            val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                            assertTileFits(requireNotNull(grid.findViewHolderForAdapterPosition(1)).itemView, "Second")
                        }
                    }
                    var windowId = -1
                    var minimum = 0
                    scenario.onActivity { activity ->
                        val decor = requireNotNull(requireNotNull(dialog).memberWindow).decorView
                        val options = requireNotNull(decor.findDescription(activity.getString(R.string.folder_options)))
                        minimum = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                        assertTrue("Options must be a full touch target", options.width >= minimum && options.height >= minimum)
                        windowId = requireNotNull(decor.createAccessibilityNodeInfo()).windowId
                    }
                    var nameNode: AccessibilityNodeInfo? = null
                    await(scenario, "Folder name accessibility node not found") {
                        nameNode = automation.windows.firstOrNull { it.id == windowId }?.root?.findClickableText("Folder")
                        nameNode != null
                    }
                    val name = requireNotNull(nameNode)
                    val bounds = Rect()
                    name.getBoundsInScreen(bounds)
                    assertTrue("Folder name must be enabled", name.isEnabled)
                    assertTrue("Folder name must be clickable", name.isClickable)
                    assertTrue("Folder name must not be editable", !name.isEditable)
                    assertTrue("Folder name must be a full touch target", bounds.width() >= minimum && bounds.height() >= minimum)
                } finally {
                    scenario.onActivity {
                        dialog?.dismiss()
                        host?.let { view -> (view.parent as? ViewGroup)?.removeView(view) }
                    }
                }
            }
        } finally {
            val info = automation.serviceInfo
            info.flags = originalFlags
            automation.serviceInfo = info
        }
    }

    @Test
    fun landscapeImmersiveFolderKeepsLargeTextPagingAndDragInsideHeader() = withFolderPreferences { preferences ->
        preferences.mode = FolderMode.IMMERSIVE
        preferences.matchDesktopSize = false
        preferences.iconPercent = 125
        preferences.labelPercent = 150
        preferences.showLabels = true
        preferences.showName = true
        preferences.rows = 2
        preferences.columns = 2
        preferences.alignBottom = false
        preferences.cardBackground = true
        preferences.horizontalPaging = true
        ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
            var previousOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            var anchor: View? = null
            var dialog: FolderDialog? = null
            var pointerDown = false
            var x = 0
            var y = 0
            var downTime = 0L
            val started = AtomicInteger()
            val moved = AtomicInteger()
            fun inject(action: Int) {
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x.toFloat(), y.toFloat(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true)) } finally { event.recycle() }
            }
            try {
                scenario.onActivity {
                    previousOrientation = it.requestedOrientation
                    it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
                await(scenario, "Home did not rotate to landscape") {
                    it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
                        it.findViewById<View>(R.id.home_content).isLaidOut
                }
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).close()
                    val home = activity.findViewById<FrameLayout>(R.id.home_content)
                    anchor = View(activity).also {
                        val size = (48 * activity.resources.displayMetrics.density + .5f).toInt()
                        home.addView(it, FrameLayout.LayoutParams(size, size, Gravity.CENTER))
                    }
                    val members = (1..20).map { member(it.toLong(), "تطبيق طويل $it") }
                    dialog = openFolder(activity, scaledContext(activity, 2f), requireNotNull(anchor), Folder(812346L, "", 0), members,
                        onDragStarted = { started.incrementAndGet(); true }, onDragMoved = { moved.incrementAndGet() })
                }
                await(scenario, "Large-text immersive folder did not open") {
                    val grid = dialog?.memberWindow?.decorView?.findViewById<FolderGridView>(R.id.folder_list)
                    grid != null && grid.isLaidOut && !grid.isLayoutRequested && grid.adapter?.itemCount == 20 &&
                        grid.findViewHolderForAdapterPosition(0) != null && (grid.layoutManager as FolderPageLayoutManager).pageItems < 20
                }
                var previousStart = 0
                var previousRowHeight = 0
                scenario.onActivity { activity ->
                    val window = requireNotNull(requireNotNull(dialog).memberWindow)
                    val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                    val manager = grid.layoutManager as FolderPageLayoutManager
                    val button = requireNotNull(window.decorView.findDescription(activity.getString(R.string.folder_options)))
                    val gridLocation = IntArray(2)
                    val buttonLocation = IntArray(2)
                    grid.getLocationOnScreen(gridLocation)
                    button.getLocationOnScreen(buttonLocation)
                    val headerHeight = 2 * (gridLocation[1] - buttonLocation[1]) - button.height
                    val titleSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 24f, grid.resources.displayMetrics)
                    assertTrue("Large title must fit in the header", headerHeight >= titleSize.roundToInt())
                    assertTileFits(requireNotNull(grid.findViewHolderForAdapterPosition(0)).itemView, "تطبيق طويل 1")
                    previousRowHeight = manager.preferredRowHeight
                    grid.scrollToPosition(6)
                }
                await(scenario, "Folder did not reach the next page") {
                    val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                    val manager = grid.layoutManager as FolderPageLayoutManager
                    if (manager.currentPageStart() > 0 && grid.findViewHolderForAdapterPosition(6) != null) {
                        previousStart = manager.currentPageStart()
                        true
                    } else false
                }
                preferences.iconPercent = 200
                scenario.onActivity { requireNotNull(dialog).refreshAppearance() }
                await(scenario, "Resizing lost the visible page") {
                    val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                    val manager = grid.layoutManager as FolderPageLayoutManager
                    return@await !grid.isLayoutRequested && manager.preferredRowHeight > previousRowHeight &&
                        previousStart in manager.currentPageStart() until manager.currentPageStart() + manager.pageItems &&
                        grid.findViewHolderForAdapterPosition(previousStart) != null
                }
                var headerTop = 0
                var outsideX = 0
                scenario.onActivity { activity ->
                    val window = requireNotNull(requireNotNull(dialog).memberWindow)
                    val grid = window.decorView.findViewById<FolderGridView>(R.id.folder_list)
                    val tile = requireNotNull(grid.findViewHolderForAdapterPosition(previousStart)).itemView
                    assertTileFits(tile, "تطبيق طويل ${previousStart + 1}")
                    val button = requireNotNull(window.decorView.findDescription(activity.getString(R.string.folder_options)))
                    val position = IntArray(2)
                    grid.getLocationOnScreen(position)
                    val gridTop = position[1]
                    outsideX = (position[0] - (12 * grid.resources.displayMetrics.density).toInt()).coerceAtLeast(1)
                    button.getLocationOnScreen(position)
                    val headerHeight = 2 * (gridTop - position[1]) - button.height
                    headerTop = gridTop - headerHeight
                    tile.getLocationOnScreen(position)
                    x = position[0] + tile.width / 2
                    y = position[1] + tile.height / 2
                }
                downTime = SystemClock.uptimeMillis()
                pointerDown = true
                inject(MotionEvent.ACTION_DOWN)
                await(scenario, "Long press did not start dragging") { started.get() > 0 }
                scenario.onActivity {
                    val grid = requireNotNull(requireNotNull(dialog).memberWindow).decorView.findViewById<FolderGridView>(R.id.folder_list)
                    val position = IntArray(2)
                    grid.getLocationOnScreen(position)
                    x = position[0] + grid.width / 2
                    y = headerTop + 1
                }
                inject(MotionEvent.ACTION_MOVE)
                scenario.onActivity {
                    assertEquals("Dragging over the header must stay in the folder", 0, moved.get())
                    assertEquals(1f, requireNotNull(requireNotNull(dialog).memberWindow).decorView.alpha, 0f)
                }
                x = outsideX
                inject(MotionEvent.ACTION_MOVE)
                await(scenario, "Dragging out did not reveal Home") { moved.get() > 0 }
                inject(MotionEvent.ACTION_UP)
                pointerDown = false
            } finally {
                if (pointerDown) inject(MotionEvent.ACTION_UP)
                scenario.onActivity {
                    dialog?.dismiss()
                    anchor?.let { view -> (view.parent as? ViewGroup)?.removeView(view) }
                    it.requestedOrientation = previousOrientation
                }
            }
        }
    }

    private fun member(id: Long, label: String) = FolderPin(id, LauncherApp(
        AppKey("fixture.geometry.$id", "Main"), label, ColorDrawable(Color.RED), badgedLabel = "$label (work)",
    ))

    private fun openFolder(
        activity: HomeActivity,
        context: Context,
        anchor: View,
        folder: Folder,
        members: List<FolderPin>,
        parent: ViewGroup = activity.findViewById(R.id.home_content),
        onLaunch: (LauncherApp) -> Unit = {},
        onDragStarted: () -> Boolean = { false },
        onDragMoved: () -> Unit = {},
    ): FolderDialog = FolderDialog(
        context = context,
        folder = folder,
        pendingMemberFocus = null,
        onLaunch = onLaunch,
        onAppInfo = {},
        onAddAppActions = { _, _ -> },
        onPrepareItemMenu = { _, _, show -> show(null) },
        onRemoveFromFolder = {},
        onEditMember = {},
        onMemberSwipe = { _, _ -> },
        onRename = {},
        onSelectApps = {},
        onSort = {},
        onShowPopup = { it.show {} },
        onDismissed = {},
        onMemberDragStarted = { onDragStarted() },
        onMemberDragMoved = { _, _ -> onDragMoved() },
        onMemberDragFinished = { _, _, _ -> false },
        onMemberReordered = { false },
    ).also {
        it.show(parent, ThemeMode.LIGHT, LauncherPalette.VESNA, anchor)
        it.update(LauncherUiState(folders = mapOf(folder.id to folder), folderContents = mapOf(folder.id to members)))
    }

    private fun scaledContext(activity: HomeActivity, fontScale: Float): Context {
        val config = Configuration(activity.resources.configuration).apply { this.fontScale = fontScale }
        val configuredResources = activity.createConfigurationContext(config).resources
        return object : ContextWrapper(activity) {
            private var inflater: LayoutInflater? = null
            override fun getResources() = configuredResources
            override fun getSystemService(name: String): Any? = if (name == Context.LAYOUT_INFLATER_SERVICE) {
                inflater ?: activity.layoutInflater.cloneInContext(this).also { inflater = it }
            } else super.getSystemService(name)
        }
    }

    private fun assertTileFits(tile: View, label: String, expectedDescription: String = "$label (work)") {
        val image = tile.findViewById<ImageView>(R.id.app_icon)
        val text = tile.findViewById<TextView>(R.id.app_label)
        val layout = requireNotNull(text.layout)
        val minimum = (48 * tile.resources.displayMetrics.density + .5f).toInt()
        assertTrue(tile.width >= minimum && tile.height >= minimum && tile.isClickable)
        assertEquals(expectedDescription, tile.contentDescription.toString())
        assertEquals(label, text.text.toString())
        assertTrue(image.left >= 0 && image.right <= tile.width && image.top >= 0 && image.bottom <= tile.height)
        assertTrue(text.left >= 0 && text.right <= tile.width && text.top >= 0 && text.bottom <= tile.height)
        val tileLocation = IntArray(2)
        tile.getLocationOnScreen(tileLocation)
        for (child in listOf(image, text)) {
            val location = IntArray(2)
            child.getLocationOnScreen(location)
            assertTrue("Child must remain vertically inside the tile on screen",
                location[1] >= tileLocation[1] && location[1] + child.height <= tileLocation[1] + tile.height)
        }
        assertTrue(text.top >= image.bottom || text.right <= image.left || text.left >= image.right)
        assertTrue("The complete label line must fit", text.height >= layout.getLineBottom(0) + text.compoundPaddingTop + text.compoundPaddingBottom)
    }

    private fun assertAnchored(panel: View, target: View) {
        assertTrue("Panel moved away from its anchor", isAnchored(panel, target))
    }

    private fun safeVisibleFrame(target: View): Rect {
        val frame = Rect()
        target.getWindowVisibleDisplayFrame(frame)
        val root = target.rootView
        val insets = ViewCompat.getRootWindowInsets(root)
        if (insets != null) {
            val safeInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val location = IntArray(2)
            root.getLocationOnScreen(location)
            val bounds = Rect(location[0] + safeInsets.left, location[1] + safeInsets.top,
                location[0] + root.width - safeInsets.right, location[1] + root.height - safeInsets.bottom)
            assertTrue("Safe visible frame must be nonempty", frame.intersect(bounds))
        }
        assertTrue("Visible frame must be nonempty", !frame.isEmpty)
        return frame
    }

    private fun isAnchored(panel: View, target: View): Boolean {
        val frame = safeVisibleFrame(target)
        val targetLocation = IntArray(2)
        val actual = IntArray(2)
        target.getLocationOnScreen(targetLocation)
        panel.getLocationOnScreen(actual)
        val margin = (8 * target.resources.displayMetrics.density + .5f).toInt()
        val x = (targetLocation[0] + target.width / 2 - panel.width / 2)
            .coerceIn(frame.left + margin, (frame.right - margin - panel.width).coerceAtLeast(frame.left + margin))
        val y = (targetLocation[1] + target.height / 2 - panel.height / 2)
            .coerceIn(frame.top + margin, (frame.bottom - margin - panel.height).coerceAtLeast(frame.top + margin))
        return abs(actual[0] - x) <= 1 && abs(actual[1] - y) <= 1
    }

    private fun AccessibilityNodeInfo.findClickableText(text: String): AccessibilityNodeInfo? {
        if (isVisibleToUser && isClickable && this.text?.toString() == text) return this
        for (index in 0 until childCount) {
            getChild(index)?.findClickableText(text)?.let { return it }
        }
        return null
    }

    private fun View.findDescription(description: String): View? {
        if (contentDescription?.toString() == description) return this
        if (this is ViewGroup) for (index in 0 until childCount) getChildAt(index).findDescription(description)?.let { return it }
        return null
    }

    private fun await(scenario: ActivityScenario<HomeActivity>, message: String, predicate: (HomeActivity) -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        do {
            var ready = false
            scenario.onActivity { ready = predicate(it) }
            if (ready) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        throw AssertionError(message)
    }

    private inline fun withFolderPreferences(block: (FolderPreferences) -> Unit) {
        val context = instrumentation.targetContext
        val stored = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val keys = listOf("folder_mode", "folder_match_desktop_size", "folder_icon_percent", "folder_show_labels",
            "folder_label_percent", "folder_show_name", "folder_grid_rows", "folder_grid_columns",
            "folder_align_bottom", "folder_card_background", "folder_horizontal_paging", "workspace_icon_scale_percent")
        val saved = keys.associateWith { stored.all[it] }
        try {
            block(FolderPreferences(context))
        } finally {
            val edit = stored.edit()
            saved.forEach { (key, value) ->
                when (value) {
                    null -> edit.remove(key)
                    is Boolean -> edit.putBoolean(key, value)
                    is Int -> edit.putInt(key, value)
                    is String -> edit.putString(key, value)
                }
            }
            edit.commit()
        }
    }
}
