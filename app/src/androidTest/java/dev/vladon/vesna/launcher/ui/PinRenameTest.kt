package dev.vladon.vesna.launcher.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Instrumentation
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import android.provider.MediaStore
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.EditText
import androidx.recyclerview.widget.RecyclerView
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.vladon.vesna.launcher.R
import dev.vladon.vesna.launcher.VesnaApplication
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.FolderEntity
import dev.vladon.vesna.launcher.data.GestureTargetStore
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WidgetEntity
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.parsePinIconOverride
import dev.vladon.vesna.launcher.data.WorkspaceItemEntity
import dev.vladon.vesna.launcher.data.WorkspacePageEntity
import dev.vladon.vesna.launcher.data.drawerProfileAccess
import dev.vladon.vesna.launcher.settings.DrawerPreferences
import dev.vladon.vesna.launcher.settings.AppearancePreferences
import dev.vladon.vesna.launcher.settings.ThemeMode
import dev.vladon.vesna.launcher.settings.FolderMode
import dev.vladon.vesna.launcher.settings.FolderPreferences
import dev.vladon.vesna.launcher.settings.PopupActionVisibility
import dev.vladon.vesna.launcher.settings.PopupMenuPreferences
import dev.vladon.vesna.launcher.workspace.CellContent
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.DockEntry
import dev.vladon.vesna.launcher.workspace.DockIdentity
import dev.vladon.vesna.launcher.workspace.DockPages
import dev.vladon.vesna.launcher.workspace.LauncherController
import dev.vladon.vesna.launcher.workspace.LauncherUiState
import dev.vladon.vesna.launcher.workspace.WidgetFixtureProvider
import dev.vladon.vesna.launcher.workspace.WidgetHostManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class PinRenameTest {
    private fun openDocumentFilter() = IntentFilter(Intent.ACTION_OPEN_DOCUMENT).apply { addDataType("*/*") }

    @Test
    fun builtInSelectionSurvivesRecreationAndOnlyChangesTheSelectedPin() = runBlocking {
        withFixture { f ->
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                f.selectPage()
                val ui = PinEditor(scenario)
                ui.open(0)
                ui.click(f.context.getString(R.string.pin_icon_change))
                ui.click(f.context.getString(R.string.pin_icon_builtin))
                ui.click(f.context.getString(R.string.pin_icon_calculator))
                scenario.recreate()
                ui.awaitRecreatedEditorReady()
                ui.click(f.context.getString(R.string.icon_swipe_done))
                withTimeoutOrNull(10_000) {
                    while (f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride) != PinIconOverride.BuiltIn("calculator")) delay(30)
                    true
                } ?: throw AssertionError("Timed out waiting for built-in pin icon")
                assertEquals(PinIconOverride.BuiltIn("calculator"), f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride))
                assertNull(f.row(f.secondId)?.iconOverride)
                ui.open(0)
                ui.click(f.context.getString(R.string.pin_icon_change))
                ui.click(f.context.getString(R.string.pin_icon_default))
                ui.click(f.context.getString(R.string.icon_swipe_done))
                withTimeoutOrNull(10_000) {
                    while (f.row(f.firstId)?.iconOverride != null) delay(30)
                    true
                } ?: throw AssertionError("Timed out waiting for default pin icon")
            }
        }
    }

    @Test
    fun galleryPickerCropsOwnedPixelsAcrossRecreationWithoutChangingOtherPins() = runBlocking {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val resolver = instrumentation.targetContext.contentResolver
        val source = Bitmap.createBitmap(320, 160, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(source)
        val paint = Paint().apply { color = Color.RED }
        canvas.drawRect(0f, 0f, 60f, 160f, paint)
        paint.color = Color.GREEN
        canvas.drawRect(60f, 0f, 160f, 160f, paint)
        paint.color = Color.BLUE
        canvas.drawRect(160f, 0f, 320f, 160f, paint)
        var uri: android.net.Uri? = null
        var monitor: Instrumentation.ActivityMonitor? = null
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "vesna_pin_icon_${SystemClock.uptimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/VesnaTests")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val imageUri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
            uri = imageUri
            requireNotNull(resolver.openOutputStream(imageUri)).use { output ->
                check(source.compress(Bitmap.CompressFormat.PNG, 100, output))
            }
            resolver.update(imageUri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            monitor = instrumentation.addMonitor(
                openDocumentFilter(),
                Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(imageUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)),
                true,
            )
            withFixture { f ->
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    val ui = PinEditor(scenario)
                    ui.open(0)
                    ui.click(f.context.getString(R.string.pin_icon_change))
                    ui.click(f.context.getString(R.string.pin_icon_gallery))
                    ui.awaitLabel(f.context.getString(R.string.pin_icon_photo_backup_title))
                    ui.awaitLabel(f.context.getString(R.string.pin_icon_photo_backup_detail))
                    assertEquals(0, requireNotNull(monitor).hits)
                    ui.click(f.context.getString(R.string.pin_icon_photo_backup_cancel))
                    assertEquals(0, requireNotNull(monitor).hits)
                    ui.click(f.context.getString(R.string.pin_icon_gallery))
                    ui.click(f.context.getString(R.string.pin_icon_photo_backup_continue))
                    ui.awaitLabel(f.context.getString(R.string.pin_icon_crop))
                    assertEquals(1, requireNotNull(monitor).hits)
                    scenario.recreate()
                    ui.awaitLabel(f.context.getString(R.string.pin_icon_crop))
                    ui.setSlider(f.context.getString(R.string.pin_icon_crop_zoom), 2f)
                    scenario.recreate()
                    ui.awaitSliderValue(f.context.getString(R.string.pin_icon_crop_zoom), 2f, scrollForward = false)
                    ui.setSlider(f.context.getString(R.string.pin_icon_crop_horizontal), 0f)
                    ui.clickCropSave(f.context.getString(R.string.pin_icon_crop_save))
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    val iconChoice = withTimeoutOrNull(10_000) {
                        var value: PinIconOverride.Image? = null
                        while (value == null) {
                            value = f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride) as? PinIconOverride.Image
                            if (value == null) delay(30)
                        }
                        value
                    } ?: throw AssertionError("Timed out waiting for cropped pin icon")
                    val (base64Png) = iconChoice
                    val bytes = Base64.getDecoder().decode(base64Png)
                    val image = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                    try {
                        assertEquals(Color.RED, image.getPixel(image.width / 2, image.height / 2))
                        assertEquals(Color.GREEN, image.getPixel(image.width * 7 / 8, image.height / 2))
                        assertNull(f.row(f.secondId)?.iconOverride)
                    } finally {
                        image.recycle()
                    }
                }
            }
        } finally {
            monitor?.let { instrumentation.removeMonitor(it) }
            source.recycle()
            uri?.let { resolver.delete(it, null, null) }
        }
    }

    @Test
    fun folderMemberGalleryStageSurvivesRecreationAndIsCleanedAfterSave() = runBlocking {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val resolver = context.contentResolver
        val bitmap = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val previousStages = context.noBackupFilesDir.listFiles().orEmpty().filter { it.name.startsWith("pin-icon-") }.map { it.name }.toSet()
        var uri: Uri? = null
        var monitor: Instrumentation.ActivityMonitor? = null
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "vesna_member_icon_${SystemClock.uptimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/VesnaTests")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val imageUri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
            uri = imageUri
            requireNotNull(resolver.openOutputStream(imageUri)).use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            resolver.update(imageUri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            monitor = instrumentation.addMonitor(openDocumentFilter(), Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(imageUri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)), true)
            withFixture { f ->
                var folderId: Long? = null
                try {
                    folderId = f.db.withTransaction {
                        val id = f.db.folderDao().insert(FolderEntity(title = "Gallery members", cellIndex = 0, pageId = f.pageId))
                        f.db.workspaceItemDao().updateFolder(f.firstId, id); f.db.workspaceItemDao().updateFolder(f.secondId, id)
                        id
                    }
                    val folder = requireNotNull(folderId)
                    ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                        f.selectPage()
                        awaitState(f.controller, "gallery folder") { it.activePageId == f.pageId && it.folderContents[folder]?.size == 2 }
                        val ui = PinEditor(scenario)
                        ui.openWorkspaceFolder(0, expectedFolderId = folder)
                        ui.awaitFolderMember(f.firstId)
                        ui.openFolderMember(f.app.accessibilityLabel, pinId = f.firstId)
                        ui.click(context.getString(R.string.pin_icon_change)); ui.click(context.getString(R.string.pin_icon_gallery))
                        ui.click(context.getString(R.string.pin_icon_photo_backup_continue))
                        ui.awaitLabel(context.getString(R.string.pin_icon_crop))
                        val stages = context.noBackupFilesDir.listFiles().orEmpty().filter { it.name.startsWith("pin-icon-") && it.name !in previousStages }
                        assertTrue("The gallery image must be privately staged", stages.isNotEmpty())
                        scenario.recreate()
                        ui.awaitLabel(context.getString(R.string.pin_icon_crop))
                        ui.clickCropSave(context.getString(R.string.pin_icon_crop_save))
                        ui.click(context.getString(R.string.icon_swipe_done))
                        withTimeoutOrNull(10_000) { while (f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride) !is PinIconOverride.Image) delay(30); true }
                            ?: throw AssertionError("The cropped folder icon was not saved")
                        assertNull(f.row(f.secondId)?.iconOverride)
                        await("The staged image is cleaned after saving") { stages.none { it.exists() } }
                    }
                } finally { folderId?.let { f.db.folderDao().deleteById(it) } }
            }
        } finally { monitor?.let(instrumentation::removeMonitor); bitmap.recycle(); uri?.let { resolver.delete(it, null, null) } }
    }

    @Test
    fun cancelledGalleryDoesNotChangeTheEditorOrPersistAnIcon() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(
            openDocumentFilter(),
            Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null),
            true,
        )
        try {
            withFixture { f ->
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    val ui = PinEditor(scenario)
                    ui.open(0)
                    ui.click(f.context.getString(R.string.pin_icon_change))
                    ui.click(f.context.getString(R.string.pin_icon_gallery))
                    ui.click(f.context.getString(R.string.pin_icon_photo_backup_continue))
                    ui.awaitLabel(f.context.getString(R.string.pin_icon_theme_title))
                    assertEquals(1, monitor.hits)
                    ui.click(f.context.getString(R.string.pin_icon_builtin))
                    ui.click(f.context.getString(R.string.pin_icon_clock))
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    withTimeoutOrNull(10_000) {
                        while (f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride) != PinIconOverride.BuiltIn("clock")) delay(30)
                        true
                    } ?: throw AssertionError("Timed out waiting for clock pin icon")
                    assertEquals(PinIconOverride.BuiltIn("clock"), f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride))
                    assertNull(f.row(f.secondId)?.iconOverride)
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun builtInAppIconChoiceUsesTheRealPersonalActivity() = runBlocking {
        withFixture { f ->
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                f.selectPage()
                val ui = PinEditor(scenario)
                ui.open(0)
                ui.click(f.context.getString(R.string.pin_icon_change))
                ui.click(f.context.getString(R.string.pin_icon_builtin))
                ui.clickFocused(f.app.label)
                ui.click(f.context.getString(R.string.icon_swipe_done))
                val expected = PinIconOverride.App(f.app.key.packageName, f.app.key.className)
                withTimeoutOrNull(10_000) {
                    while (f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride) != expected) delay(30)
                    true
                } ?: throw AssertionError("Timed out waiting for app pin icon")
                assertEquals(expected, f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride))
                assertNull(f.row(f.secondId)?.iconOverride)
            }
        }
    }

    @Test
    fun crossProfileGalleryResultPreservesExistingIcon() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = instrumentation.addMonitor(
            openDocumentFilter(),
            Instrumentation.ActivityResult(
                Activity.RESULT_OK,
                Intent().setData(Uri.parse("content://10@example.provider/document/1")),
            ),
            true,
        )
        try {
            withFixture { f ->
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    val ui = PinEditor(scenario)
                    ui.open(0)
                    ui.click(f.context.getString(R.string.pin_icon_change))
                    ui.click(f.context.getString(R.string.pin_icon_builtin))
                    ui.click(f.context.getString(R.string.pin_icon_clock))
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    withTimeoutOrNull(10_000) {
                        while (f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride) != PinIconOverride.BuiltIn("clock")) delay(30)
                        true
                    } ?: throw AssertionError("Timed out waiting for clock pin icon")
                    ui.open(0)
                    ui.click(f.context.getString(R.string.pin_icon_change))
                    ui.click(f.context.getString(R.string.pin_icon_gallery))
                    ui.click(f.context.getString(R.string.pin_icon_photo_backup_continue))
                    ui.awaitLabel(f.context.getString(R.string.pin_icon_theme_title))
                    assertEquals(1, monitor.hits)
                    ui.click(f.context.getString(R.string.settings_style_back))
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    await("Saving the unchanged icon closes the editor") { ui.closed() }
                    f.pinReadBarrier()
                    assertEquals(PinIconOverride.BuiltIn("clock"), f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride))
                    assertNull(f.row(f.secondId)?.iconOverride)
                }
            }
        } finally {
            instrumentation.removeMonitor(monitor)
        }
    }

    @Test
    fun backAndSavePersistOnlyTheEditedPin() = runBlocking {
        withFixture { f ->
            val sqlite = f.db.openHelper.writableDatabase
            val counter = "pin_rename_writes_${f.firstId}"
            val trigger = "pin_rename_counter_${f.firstId}"
            try {
                sqlite.execSQL("CREATE TABLE $counter (n INTEGER NOT NULL)")
                sqlite.execSQL("INSERT INTO $counter VALUES (0)")
                sqlite.execSQL(
                    "CREATE TRIGGER $trigger AFTER UPDATE OF customLabel ON workspace_items " +
                        "WHEN OLD.id = ${f.firstId} BEGIN UPDATE $counter SET n = n + 1; END",
                )
                fun writes() = sqlite.query("SELECT n FROM $counter").use { cursor ->
                    check(cursor.moveToFirst())
                    cursor.getInt(0)
                }

                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    val ui = PinEditor(scenario)
                    ui.open(0)
                    ui.awaitLabel(f.context.getString(R.string.folder_shortcut_app_label))
                    await("The editor has a collapsed selection and the keyboard is hidden") {
                        val editor = ui.editor()
                        editor != null && editor.textSelectionStart >= 0 &&
                            editor.textSelectionStart == editor.textSelectionEnd && !ui.keyboardVisible()
                    }
                    ui.setText("  Back label  ")
                    scenario.recreate()
                    await("Recreation retains the uncommitted pin draft") { ui.editor()?.text?.toString() == "  Back label  " }
                    assertNull(f.row(f.firstId)?.customLabel)
                    await("The pin editor opens the keyboard") { ui.keyboardVisible() }
                    ui.back()
                    ui.awaitKeyboardHidden("First Back hides the keyboard but keeps the editor")
                    scenario.recreate()
                    ui.awaitRecreatedEditorReady()
                    ui.awaitKeyboardHidden("Recreation keeps the keyboard hidden")
                    ui.back()
                    ui.awaitClosed("Second Back closes the editor")
                    scenario.recreate()
                    f.awaitPin(0, f.firstId, f.app.label)
                    assertNull(f.row(f.firstId)?.customLabel)
                    assertNull("The second pin of the same app must be unchanged", f.row(f.secondId)?.customLabel)
                    f.awaitPin(1, f.secondId, f.app.label)
                    assertEquals(0, writes())

                    ui.open(0)
                    assertEquals(f.app.label, ui.editor()?.text?.toString())
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    await("Saving an unchanged name closes the editor") { ui.closed() }
                    f.pinReadBarrier()
                    assertEquals("Unchanged Save must not write", 0, writes())
                    ui.open(0)
                    assertEquals(f.app.label, ui.editor()?.text?.toString())
                    ui.hideKeyboard()
                    ui.back()
                    ui.awaitClosed("Back on an unchanged name closes the editor")
                    f.pinReadBarrier()
                    assertEquals("Unchanged Back must not write", 0, writes())

                    ui.open(0)
                    ui.setText("  Saved name  ")
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    scenario.recreate()
                    try {
                        val retry = f.context.getString(R.string.rename_save_retry)
                        await("The save completes or offers a retry after recreation") {
                            val state = f.controller.state.value
                            val pin = state.workspaceCells[0] as? CellContent.App
                            (state.activePageId == f.pageId && pin?.pinId == f.firstId && pin.app.label == "Saved name") || ui.hasLabel(retry)
                        }
                        if (ui.hasLabel(retry)) {
                            ui.awaitProfileDraft(f.app.key.userSerial, "  Saved name  ")
                            assertNull("A failed in-flight save must not write the edited pin", f.row(f.firstId)?.customLabel)
                            assertNull("A failed in-flight save must not write the duplicate pin", f.row(f.secondId)?.customLabel)
                            assertEquals("A failed in-flight save must not produce a label write", 0, writes())
                            ui.click(f.context.getString(R.string.icon_swipe_done))
                        }
                        f.awaitPin(0, f.firstId, "Saved name")
                        ui.awaitClosed("Saving the pin closes the editor")
                    } catch (error: AssertionError) {
                        val state = f.controller.state.value
                        val pin = state.workspaceCells[0] as? CellContent.App
                        val editor = ui.editor()
                        throw AssertionError("Saved name after recreation: activePage=${state.activePageId}, fixturePage=${f.pageId}, pinId=${pin?.pinId}, pinLabel=${pin?.app?.label}, rowLabel=${f.row(f.firstId)?.customLabel}, writes=${writes()}, editorDraft=${editor?.text}, retryVisible=${ui.hasLabel(f.context.getString(R.string.rename_save_retry))}, keyboardVisible=${ui.keyboardVisible()}", error)
                    }
                    assertEquals("Saved name", f.row(f.firstId)?.customLabel)
                    assertNull(f.row(f.secondId)?.customLabel)
                    assertEquals(1, writes())

                    val instrumentation = InstrumentationRegistry.getInstrumentation()
                    val monitor = instrumentation.addMonitor(f.app.key.className, null, true)
                    try {
                        ui.tap(0, f.firstId)
                        await("The renamed pin still launches the original app component") { monitor.hits > 0 }
                    } finally {
                        instrumentation.removeMonitor(monitor)
                    }
                    scenario.onActivity { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).openSearch()
                        activity.findViewById<EditText>(R.id.drawer_search).setText(f.app.label)
                    }
                    await("Drawer search keeps the original app label") {
                        var original = false
                        scenario.onActivity { activity ->
                            val list = activity.findViewById<RecyclerView>(R.id.drawer_list)
                            val entries = (list.adapter as? DrawerAppsAdapter)?.currentList.orEmpty()
                            original = entries.any { it is DrawerEntry.App && it.app.key == f.app.key && it.label == f.app.label }
                        }
                        original
                    }
                    scenario.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }
                }
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    val ui = PinEditor(scenario)
                    f.awaitPin(0, f.firstId, "Saved name")
                    assertEquals("Saved name", f.row(f.firstId)?.customLabel)
                    assertNull(f.row(f.secondId)?.customLabel)

                    ui.open(0)
                    ui.setText("Discard by cancel")
                    ui.hideKeyboard()
                    ui.click(f.context.getString(android.R.string.cancel))
                    await("Cancel closes the editor") { ui.closed() }
                    f.pinReadBarrier()
                    assertEquals("Saved name", f.row(f.firstId)?.customLabel)
                    assertEquals(1, writes())

                    ui.open(0)
                    ui.setText("  Saved name  ")
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    await("Saving a name with added whitespace closes the editor") { ui.closed() }
                    f.pinReadBarrier()
                    assertEquals("Saved name", f.row(f.firstId)?.customLabel)
                    assertEquals(1, writes())

                    f.db.workspaceItemDao().updateCustomLabel(f.firstId, "  Imported name  ")
                    f.awaitPin(0, f.firstId, "  Imported name  ")
                    ui.open(0)
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    await("Saving an unchanged imported name closes the editor") { ui.closed() }
                    f.pinReadBarrier()
                    assertEquals("  Imported name  ", f.row(f.firstId)?.customLabel)
                    assertEquals(2, writes())

                    ui.open(0)
                    ui.setText("Imported name")
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    f.awaitPin(0, f.firstId, "Imported name")
                    assertEquals("Imported name", f.row(f.firstId)?.customLabel)
                    assertEquals(3, writes())

                    ui.open(0)
                    ui.setText("   ")
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    await("Save rejects a blank name and exposes the existing validation error") {
                        ui.editor()?.error?.toString() == f.context.getString(R.string.name_required)
                    }
                    assertEquals("Imported name", f.row(f.firstId)?.customLabel)
                    await("Invalid Save opens the keyboard for correction") { ui.keyboardVisible() && ui.editor()?.isFocused == true }
                    ui.hideKeyboard()
                    assertEquals("   ", ui.editor()?.text?.toString())
                    assertEquals(f.context.getString(R.string.name_required), ui.editor()?.error?.toString())
                    ui.click(f.context.getString(R.string.rename_reset))
                    await("Reset closes the editor") { ui.closed() }
                    f.awaitPin(0, f.firstId, f.app.label)
                    assertNull("Reset clears the pin override", f.row(f.firstId)?.customLabel)
                    assertNull(f.row(f.secondId)?.customLabel)
                    assertEquals(4, writes())

                    ui.open(0)
                    assertEquals(f.app.label, ui.editor()?.text?.toString())
                    ui.hideKeyboard()
                    ui.back()
                    ui.awaitClosed("Back on the unchanged default name closes the editor")
                    f.pinReadBarrier()
                    assertNull(f.row(f.firstId)?.customLabel)
                    assertEquals(4, writes())
                }
                ActivityScenario.launch(HomeActivity::class.java).use {
                    f.selectPage()
                    f.awaitPin(0, f.firstId, f.app.label)
                    f.awaitPin(1, f.secondId, f.app.label)
                    assertNull(f.row(f.firstId)?.customLabel)
                }
            } finally {
                sqlite.execSQL("DROP TRIGGER IF EXISTS $trigger")
                sqlite.execSQL("DROP TABLE IF EXISTS $counter")
            }
        }
    }

    @Test
    fun folderMemberEditorPersistsAndDispatchesWithoutChangingDuplicate() = runBlocking {
        withFixture { f ->
            var folderId: Long? = null
            try {
                folderId = f.db.withTransaction {
                    val id = f.db.folderDao().insert(FolderEntity(title = "Member edits", cellIndex = 0, pageId = f.pageId))
                    f.db.workspaceItemDao().updateFolder(f.firstId, id)
                    f.db.workspaceItemDao().updateFolder(f.secondId, id)
                    id
                }
                val folder = requireNotNull(folderId)
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    awaitState(f.controller, "folder fixture") { it.activePageId == f.pageId && it.folderContents[folder]?.size == 2 }
                    val ui = PinEditor(scenario)
                    ui.openWorkspaceFolder(0)
                    ui.openFolderMember(f.app.accessibilityLabel)
                    ui.click(f.context.getString(R.string.pin_icon_change))
                    ui.click(f.context.getString(R.string.pin_icon_builtin))
                    ui.click(f.context.getString(R.string.pin_icon_clock))
                    ui.click(f.context.getString(R.string.icon_swipe_up))
                    ui.chooseSwipeApp(f.app)
                    ui.click(f.context.getString(R.string.icon_swipe_down))
                    ui.chooseSwipeApp(f.app)
                    ui.setText("Folder alias")
                    scenario.recreate()
                    ui.awaitRecreatedEditorReady(keyboardShown = true)
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    awaitState(f.controller, "edited folder member") { state ->
                        state.folderContents[folder].orEmpty().any { it.id == f.firstId && it.app.label == "Folder alias" && it.swipeTarget == f.app.key && it.swipeDownTarget == f.app.key }
                    }
                    val first = requireNotNull(f.row(f.firstId))
                    assertEquals(PinIconOverride.BuiltIn("clock"), first.iconOverride?.let(::parsePinIconOverride))
                    assertEquals("Folder alias", first.customLabel)
                    f.assertProtectedSwipe(first.swipePackage, first.swipeClass, first.swipeUserSerial, f.app.key)
                    f.assertProtectedSwipe(first.swipeDownPackage, first.swipeDownClass, first.swipeDownUserSerial, f.app.key)
                    assertNull(f.row(f.secondId)?.customLabel)
                    assertNull(f.row(f.secondId)?.iconOverride)
                    assertNull(f.row(f.secondId)?.swipePackage)
                    ui.openFolderMember("Folder alias")
                    assertEquals("Folder alias", ui.editor()?.text?.toString())
                    ui.back()
                    await("The member editor closes back to the folder") { ui.editor() == null }
                    val instrumentation = InstrumentationRegistry.getInstrumentation()
                    val monitor = instrumentation.addMonitor(f.app.key.className, null, true)
                    try {
                        ui.swipeFolderMember("Folder alias", false)
                        await("Folder member swipe up launches the selected app") { monitor.hits > 0 }
                        val hits = monitor.hits
                        ui.swipeFolderMember("Folder alias", true)
                        await("Folder member swipe down launches the selected app") { monitor.hits > hits }
                        val downHits = monitor.hits
                        ui.accessibilitySwipeFolderMember("Folder alias", down = false)
                        await("Accessible swipe launches its target") { monitor.hits > downHits }
                    } finally { instrumentation.removeMonitor(monitor) }
                }
            } finally { folderId?.let { f.db.folderDao().deleteById(it) } }
        }
    }

    @Test
    fun dockFolderMemberUsesSameEditorAndSwipeDispatch() = runBlocking {
        withFixture { f ->
            val repository = VesnaApplication.graph(f.context).workspaceRepository
            val original = f.controller.state.value
            val folders = FolderPreferences(f.context)
            val originalMode = folders.mode
            var folderId: Long? = null
            try {
                folders.mode = FolderMode.IMMERSIVE
                repository.setDockGeometry(DockPages.MAX_CAPACITY, DockPages.MAX_PAGES)
                val expanded = awaitState(f.controller, "expanded dock") { it.dockCapacity == DockPages.MAX_CAPACITY && it.dockPageCount == DockPages.MAX_PAGES }
                val slot = (0 until DockPages.totalCapacity(DockPages.MAX_CAPACITY, DockPages.MAX_PAGES)).firstOrNull { it !in expanded.dock.slots }
                assumeTrue("An empty dock slot is required", slot != null)
                val dockSlot = requireNotNull(slot)
                folderId = f.db.withTransaction {
                    val id = f.db.folderDao().insert(FolderEntity(title = "Dock members", cellIndex = dockSlot, pageId = null, container = Container.DOCK.name))
                    f.db.workspaceItemDao().updateFolder(f.firstId, id)
                    f.db.workspaceItemDao().updateFolder(f.secondId, id)
                    id
                }
                val folder = requireNotNull(folderId)
                awaitState(f.controller, "dock folder") { it.dock.slots[dockSlot] == DockIdentity.Folder(folder) && it.folderContents[folder]?.size == 2 }
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    val ui = PinEditor(scenario)
                    ui.openDockFolder(dockSlot)
                    ui.openFolderMember(f.app.accessibilityLabel)
                    ui.click(f.context.getString(R.string.icon_swipe_up))
                    ui.chooseSwipeApp(f.app)
                    ui.setText("Dock folder alias")
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    awaitState(f.controller, "dock folder member saved") { state -> state.folderContents[folder].orEmpty().any { pin -> pin.id == f.firstId && pin.app.label == "Dock folder alias" && pin.swipeTarget == f.app.key } }
                    assertNull(f.row(f.secondId)?.customLabel)
                    scenario.recreate()
                    ui.awaitFolderMember(f.firstId, expectedLabel = "Dock folder alias")
                    ui.openFolderMember("Dock folder alias", pinId = f.firstId)
                    assertEquals("Dock folder alias", ui.editor()?.text?.toString())
                    ui.back()
                    await("Dock folder editor closes") { ui.editor() == null }
                    val instrumentation = InstrumentationRegistry.getInstrumentation()
                    val monitor = instrumentation.addMonitor(f.app.key.className, null, true)
                    try {
                        ui.swipeFolderMember("Dock folder alias", false)
                        await("Dock folder member swipe launches its target") { monitor.hits > 0 }
                    } finally { instrumentation.removeMonitor(monitor) }
                }
            } finally {
                try { folderId?.let { f.db.folderDao().deleteById(it) } } finally {
                    try { repository.setDockGeometry(original.dockCapacity, original.dockPageCount) } finally { folders.mode = originalMode }
                }
            }
        }
    }

    @Test
    fun folderMemberEditorClosesOnLockMoveRemovalAndUnavailableProfile() = runBlocking {
        withFixture { f ->
            var folderA: Long? = null
            var folderB: Long? = null
            try {
                f.db.withTransaction {
                    folderA = f.db.folderDao().insert(FolderEntity(title = "A", cellIndex = 0, pageId = f.pageId))
                    folderB = f.db.folderDao().insert(FolderEntity(title = "B", cellIndex = 2, pageId = f.pageId))
                    f.db.workspaceItemDao().updateFolder(f.firstId, requireNotNull(folderA))
                    f.db.workspaceItemDao().updateFolder(f.secondId, requireNotNull(folderA))
                }
                val a = requireNotNull(folderA)
                val b = requireNotNull(folderB)
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    awaitState(f.controller, "folder fixture") { it.activePageId == f.pageId && it.folderContents[a]?.size == 2 }
                    val ui = PinEditor(scenario)
                    ui.openWorkspaceFolder(0)
                    ui.openFolderMember(f.app.accessibilityLabel)
                    ui.setText("Locked draft")
                    assertTrue(f.prefs.edit().putBoolean("workspace_layout_locked", true).commit())
                    await("Lock closes the folder member editor") { ui.editor() == null }
                    assertNull(f.row(f.firstId)?.customLabel)
                    assertTrue(f.prefs.edit().putBoolean("workspace_layout_locked", false).commit())
                    ui.openFolderMember(f.app.accessibilityLabel)
                    ui.setText("Moved draft")
                    f.db.workspaceItemDao().updateFolder(f.firstId, b)
                    awaitState(f.controller, "member moved") { it.folderContents[b].orEmpty().any { pin -> pin.id == f.firstId } }
                    await("Moving the member closes the editor") { ui.editor() == null }
                    assertNull(f.row(f.firstId)?.customLabel)
                    f.db.workspaceItemDao().updateFolder(f.firstId, a)
                    awaitState(f.controller, "member returned") { it.folderContents[a].orEmpty().any { pin -> pin.id == f.firstId } }
                    ui.openFolderMember(f.app.accessibilityLabel)
                    ui.setText("Unavailable draft")
                    val entered = CountDownLatch(1)
                    val release = CountDownLatch(1)
                    try {
                        scenario.onActivity { activity ->
                            activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = { required ->
                                entered.countDown()
                                release.await(15, TimeUnit.SECONDS)
                                drawerProfileAccess(f.context, required)
                            }
                        }
                        assertTrue("Profile refresh entered", entered.await(5, TimeUnit.SECONDS))
                        await("Pending profile refresh hides the member editor") {
                            var pending = false
                            scenario.onActivity { pending = it.findViewById<DrawerView>(R.id.drawer).profileAccessPending }
                            pending && ui.editor() == null && !ui.folderMemberVisible(f.app.accessibilityLabel)
                        }
                        scenario.onActivity { activity ->
                            assertTrue(activity.findViewById<DrawerView>(R.id.drawer).profileAccessPending)
                            assertTrue(requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(0)).performClick())
                            val dialogField = HomeActivity::class.java.getDeclaredField("folderDialog").apply { isAccessible = true }
                            assertNull(dialogField.get(activity))
                        }
                        assertFalse(ui.folderMemberVisible(f.app.accessibilityLabel))
                        assertNull(f.row(f.firstId)?.customLabel)
                    } finally {
                        release.countDown()
                    }
                    await("Available profile restores the member editor draft") {
                        ui.editor()?.text?.toString() == "Unavailable draft"
                    }
                    scenario.onActivity { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = {
                            dev.vladon.vesna.launcher.data.DrawerProfileAccess(emptySet(), false, reportedSerials = setOf(f.app.key.userSerial), personalSerial = f.app.key.userSerial)
                        }
                    }
                    await("Unavailable profile refresh resolves") {
                        var unavailable = false
                        scenario.onActivity {
                            val drawer = it.findViewById<DrawerView>(R.id.drawer)
                            unavailable = !drawer.profileAccessPending && f.app.key.userSerial !in drawer.eligibleProfileSerials
                        }
                        unavailable
                    }
                    await("Unavailable profile closes the member editor") { ui.editor() == null }
                    assertNull(f.row(f.firstId)?.customLabel)
                    scenario.onActivity { activity -> activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = { required -> drawerProfileAccess(f.context, required) } }
                    await("Profile is available again") {
                        var available = false
                        scenario.onActivity {
                            val drawer = it.findViewById<DrawerView>(R.id.drawer)
                            available = !drawer.profileAccessPending && f.app.key.userSerial in drawer.eligibleProfileSerials
                        }
                        available
                    }
                    ui.openWorkspaceFolder(0)
                    ui.openFolderMember(f.app.accessibilityLabel)
                    ui.setText("Removed draft")
                    f.db.workspaceItemDao().deleteById(f.firstId)
                    await("Removing the member closes the editor") { ui.editor() == null }
                    assertNull(f.row(f.firstId))
                    assertNull(f.row(f.secondId)?.customLabel)
                    awaitState(f.controller, "only the second folder member remains") {
                        it.folderContents[a].orEmpty().map { pin -> pin.id } == listOf(f.secondId)
                    }
                    ui.awaitFolderMember(f.secondId, onlyMember = true)
                    ui.openFolderMember(f.app.accessibilityLabel, pinId = f.secondId)
                    ui.setText("Deleted folder draft")
                    f.db.folderDao().deleteById(a)
                    await("Deleting the folder closes the member editor") { ui.editor() == null }
                    assertNull(f.row(f.secondId)?.customLabel)
                }
            } finally { folderA?.let { f.db.folderDao().deleteById(it) }; folderB?.let { f.db.folderDao().deleteById(it) } }
        }
    }

    @Test
    fun swipeAppSelectionSurvivesRecreationAndNoneClearsOnlyThatPin() = runBlocking {
        withFixture { f ->
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                f.selectPage()
                val ui = PinEditor(scenario)
                ui.open(0)
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_up))
                ui.chooseSwipeApp(f.app)
                scenario.recreate()
                ui.awaitRecreatedEditorReady()
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_done))
                awaitState(f.controller, "swipe target saved") { state ->
                    state.activePageId == f.pageId &&
                        (state.workspaceCells[0] as? CellContent.App)?.swipeTarget == f.app.key
                }
                val first = requireNotNull(f.row(f.firstId))
                assertEquals(f.app.key, requireNotNull(f.controller.pinForEdit(f.firstId, 0, f.pageId, f.app.key)).swipeTarget)
                f.assertProtectedSwipe(first.swipePackage, first.swipeClass, first.swipeUserSerial, f.app.key)
                assertNull(f.row(f.secondId)?.swipePackage)

                val instrumentation = InstrumentationRegistry.getInstrumentation()
                val monitor = instrumentation.addMonitor(f.app.key.className, null, true)
                try {
                    ui.tap(0, f.firstId)
                    await("Tapping the pin launches the original app") { monitor.hits > 0 }
                    val tapHits = monitor.hits
                    ui.swipe(0)
                    await("Swiping the pin launches the selected app") { monitor.hits > tapHits }
                } finally {
                    instrumentation.removeMonitor(monitor)
                }

                ui.open(0)
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_up))
                ui.clickPicker(f.context.getString(R.string.icon_swipe_none))
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_done))
                awaitState(f.controller, "swipe target cleared") { state ->
                    val pin = state.workspaceCells[0] as? CellContent.App
                    state.activePageId == f.pageId && pin != null && pin.swipeTarget == null
                }
                assertNull(f.row(f.firstId)?.swipePackage)
                assertNull(f.row(f.secondId)?.swipePackage)

                val clearedMonitor = instrumentation.addMonitor(f.app.key.className, null, true)
                try {
                    ui.awaitSwipeTarget(0, f.firstId, null)
                    ui.swipe(0)
                    instrumentation.waitForIdleSync()
                    assertEquals("None swipe target must not launch the original app", 0, clearedMonitor.hits)
                    scenario.onActivity { it.findViewById<DrawerView>(R.id.drawer).close() }

                    val missing = AppKey(f.app.key.packageName, f.app.key.className, Long.MAX_VALUE)
                    assertTrue(VesnaApplication.graph(f.context).workspaceRepository.editWorkspacePin(f.firstId, 0, f.pageId, f.app.key, null, missing, false, null, null, null))
                    awaitState(f.controller, "missing profile swipe target rendered") { state ->
                        state.activePageId == f.pageId &&
                            (state.workspaceCells[0] as? CellContent.App)?.swipeTarget == missing
                    }
                    ui.awaitSwipeTarget(0, f.firstId, missing)
                    val missingRow = requireNotNull(f.row(f.firstId))
                    f.assertProtectedSwipe(missingRow.swipePackage, missingRow.swipeClass, missingRow.swipeUserSerial, missing)
                    ui.swipe(0)
                    instrumentation.waitForIdleSync()
                    assertEquals("Missing-profile swipe target must not launch the original app", 0, clearedMonitor.hits)
                    scenario.onActivity { activity ->
                        assertFalse(activity.findViewById<DrawerView>(R.id.drawer).isOpen)
                    }
                } finally {
                    instrumentation.removeMonitor(clearedMonitor)
                }
            }
        }
    }

    @Test
    fun bothSwipeDirectionsSurviveRecreationAndClearIndependently() = runBlocking {
        withFixture { f ->
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                f.selectPage()
                val ui = PinEditor(scenario)
                ui.open(0)
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_up))
                ui.chooseSwipeApp(f.app)
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_down))
                scenario.recreate()
                ui.chooseSwipeApp(f.app)
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_done))
                awaitState(f.controller, "both swipe targets saved after recreation") { state ->
                    val pin = state.workspaceCells[0] as? CellContent.App
                    state.activePageId == f.pageId && pin != null && pin.swipeTarget == f.app.key && pin.swipeDownTarget == f.app.key
                }
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                val monitor = instrumentation.addMonitor(f.app.key.className, null, true)
                try {
                    ui.swipe(0)
                    await("Swiping up launches the selected app") { monitor.hits > 0 }
                    val upHits = monitor.hits
                    ui.swipe(0, down = true)
                    await("Swiping down launches the selected app") { monitor.hits > upHits }
                } finally {
                    instrumentation.removeMonitor(monitor)
                }
                ui.open(0)
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_down))
                ui.clickPicker(f.context.getString(R.string.icon_swipe_none))
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_done))
                awaitState(f.controller, "down cleared without changing up") { state ->
                    val pin = state.workspaceCells[0] as? CellContent.App
                    state.activePageId == f.pageId && pin != null && pin.swipeTarget == f.app.key && pin.swipeDownTarget == null
                }
                ui.open(0)
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_down))
                ui.chooseSwipeApp(f.app)
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_up))
                ui.clickPicker(f.context.getString(R.string.icon_swipe_none))
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_done))
                awaitState(f.controller, "up cleared without changing down") { state ->
                    val pin = state.workspaceCells[0] as? CellContent.App
                    state.activePageId == f.pageId && pin != null && pin.swipeTarget == null && pin.swipeDownTarget == f.app.key
                }
                val row = requireNotNull(f.row(f.firstId))
                assertNull(row.swipePackage)
                assertEquals(f.app.key, requireNotNull(f.controller.pinForEdit(f.firstId, 0, f.pageId, f.app.key)).swipeDownTarget)
                f.assertProtectedSwipe(row.swipeDownPackage, row.swipeDownClass, row.swipeDownUserSerial, f.app.key)
                assertNull(f.row(f.secondId)?.swipeDownPackage)

                ui.open(0)
                ui.hideKeyboard()
                ui.click(f.context.getString(R.string.icon_swipe_down))
                ui.clickPicker(f.context.getString(R.string.icon_swipe_none))
                val changedUp = AppKey(f.app.key.packageName, f.app.key.className, Long.MAX_VALUE)
                assertTrue(VesnaApplication.graph(f.context).workspaceRepository.editWorkspacePin(f.firstId, 0, f.pageId, f.app.key, null, changedUp, false, null, f.app.key, f.app.key))
                val expectedStaleRow = requireNotNull(f.row(f.firstId))
                ui.awaitSwipeTarget(0, f.firstId, changedUp)
                ui.awaitClosed("Changing the pin closes its stale editor", cell = 0)
                f.pinReadBarrier()
                val unchanged = requireNotNull(f.row(f.firstId))
                assertEquals(expectedStaleRow, unchanged)
                val resolved = requireNotNull(f.controller.pinForEdit(f.firstId, 0, f.pageId, f.app.key))
                assertEquals(changedUp, resolved.swipeTarget)
                assertEquals(f.app.key, resolved.swipeDownTarget)
                f.assertProtectedSwipe(unchanged.swipePackage, unchanged.swipeClass, unchanged.swipeUserSerial, changedUp)
                f.assertProtectedSwipe(unchanged.swipeDownPackage, unchanged.swipeDownClass, unchanged.swipeDownUserSerial, f.app.key)
            }
        }
    }

    @Test
    fun failedSaveKeepsDraftAndIconForRetry() = runBlocking {
        withFixture { f ->
            val sqlite = f.db.openHelper.writableDatabase
            val trigger = "pin_save_retry_${f.firstId}"
            try {
                sqlite.execSQL(
                    "CREATE TRIGGER $trigger BEFORE UPDATE OF customLabel ON workspace_items " +
                        "WHEN OLD.id = ${f.firstId} BEGIN SELECT RAISE(ABORT, 'save blocked'); END",
                )
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    val ui = PinEditor(scenario)
                    ui.open(0)
                    ui.click(f.context.getString(R.string.pin_icon_change))
                    ui.click(f.context.getString(R.string.pin_icon_builtin))
                    ui.click(f.context.getString(R.string.pin_icon_clock))
                    ui.setText("Retry draft")
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    ui.awaitLabel(f.context.getString(R.string.rename_save_retry))
                    assertEquals("Retry draft", ui.editor()?.text?.toString())
                    assertNull(f.row(f.firstId)?.customLabel)
                    assertNull(f.row(f.firstId)?.iconOverride)
                    sqlite.execSQL("DROP TRIGGER $trigger")
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    f.awaitPin(0, f.firstId, "Retry draft")
                    assertEquals(PinIconOverride.BuiltIn("clock"), f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride))
                    assertNull(f.row(f.secondId)?.customLabel)
                    assertNull(f.row(f.secondId)?.iconOverride)
                }
            } finally {
                sqlite.execSQL("DROP TRIGGER IF EXISTS $trigger")
            }
        }
    }

    @Test
    fun inFlightSaveSurvivesRecreationAndFailsClosedOnProfileLoss() = runBlocking {
        withFixture { f ->
            val sqlite = f.db.openHelper.writableDatabase
            val counter = "pin_save_race_writes_${f.firstId}"
            val trigger = "pin_save_race_counter_${f.firstId}"
            try {
                sqlite.execSQL("CREATE TABLE $counter (n INTEGER NOT NULL)")
                sqlite.execSQL("INSERT INTO $counter VALUES (0)")
                sqlite.execSQL(
                    "CREATE TRIGGER $trigger AFTER UPDATE OF customLabel ON workspace_items " +
                        "WHEN OLD.id = ${f.firstId} BEGIN UPDATE $counter SET n = n + 1; END",
                )
                fun writes() = sqlite.query("SELECT n FROM $counter").use {
                    check(it.moveToFirst())
                    it.getInt(0)
                }
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    val ui = PinEditor(scenario)
                    ui.open(0)
                    ui.click(f.context.getString(R.string.pin_icon_change))
                    ui.click(f.context.getString(R.string.pin_icon_builtin))
                    ui.click(f.context.getString(R.string.pin_icon_clock))
                    ui.setText("Retained draft")
                    ui.hideKeyboard()

                    val armed = AtomicBoolean(false)
                    val entered = CountDownLatch(1)
                    val release = CountDownLatch(1)
                    try {
                        scenario.onActivity { activity ->
                            activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = { required ->
                                if (armed.get() && Thread.currentThread().stackTrace.any {
                                        it.className.startsWith("dev.vladon.vesna.launcher.workspace.") &&
                                            (it.className.contains("editWorkspacePin") || it.methodName.contains("editWorkspacePin"))
                                    } && armed.compareAndSet(true, false)) {
                                    entered.countDown()
                                    check(release.await(20, TimeUnit.SECONDS))
                                }
                                drawerProfileAccess(f.context, required)
                            }
                        }
                        ui.awaitProfileDraft(f.app.key.userSerial, "Retained draft")
                        armed.set(true)
                        ui.click(f.context.getString(R.string.icon_swipe_done))
                        assertTrue("Save entered the live profile check", entered.await(10, TimeUnit.SECONDS))
                        ui.awaitSaveDisabled("Done is disabled while saving")
                        scenario.recreate()
                    } finally {
                        release.countDown()
                    }
                    ui.awaitLabel(f.context.getString(R.string.rename_save_retry))
                    assertEquals("Retained draft", ui.editor()?.text?.toString())
                    assertNull(f.row(f.firstId)?.customLabel)
                    assertNull(f.row(f.firstId)?.iconOverride)
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    f.awaitPin(0, f.firstId, "Retained draft")
                    assertEquals(PinIconOverride.BuiltIn("clock"), f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride))
                    assertEquals(1, writes())
                    assertNull(f.row(f.secondId)?.customLabel)

                    ui.open(0)
                    ui.setText("Revoked draft")
                    ui.hideKeyboard()
                    val lossArmed = AtomicBoolean(false)
                    val lossEntered = CountDownLatch(1)
                    val lossRelease = CountDownLatch(1)
                    try {
                        scenario.onActivity { activity ->
                            activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = { required ->
                                if (lossArmed.get() && Thread.currentThread().stackTrace.any {
                                        it.className.startsWith("dev.vladon.vesna.launcher.workspace.") &&
                                            (it.className.contains("editWorkspacePin") || it.methodName.contains("editWorkspacePin"))
                                    } && lossArmed.compareAndSet(true, false)) {
                                    lossEntered.countDown()
                                    check(lossRelease.await(20, TimeUnit.SECONDS))
                                }
                                drawerProfileAccess(f.context, required)
                            }
                        }
                        ui.awaitProfileDraft(f.app.key.userSerial, "Revoked draft")
                        lossArmed.set(true)
                        ui.click(f.context.getString(R.string.icon_swipe_done))
                        assertTrue("Second save entered the live profile check", lossEntered.await(10, TimeUnit.SECONDS))
                        ui.awaitSaveDisabled("Second save is disabled")
                        scenario.onActivity { activity ->
                            activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = {
                                dev.vladon.vesna.launcher.data.DrawerProfileAccess(
                                    emptySet(), false, reportedSerials = setOf(f.app.key.userSerial),
                                    personalSerial = f.app.key.userSerial,
                                )
                            }
                        }
                        await("Revoked profile closes the editor") {
                            var unavailable = false
                            scenario.onActivity {
                                val drawer = it.findViewById<DrawerView>(R.id.drawer)
                                unavailable = !drawer.profileAccessPending && f.app.key.userSerial !in drawer.eligibleProfileSerials
                            }
                            unavailable && ui.closed()
                        }
                    } finally {
                        lossRelease.countDown()
                    }
                    f.pinReadBarrier()
                    assertEquals("Retained draft", f.row(f.firstId)?.customLabel)
                    assertEquals(PinIconOverride.BuiltIn("clock"), f.row(f.firstId)?.iconOverride?.let(::parsePinIconOverride))
                    assertEquals(1, writes())
                    assertNull(f.row(f.secondId)?.customLabel)
                }
            } finally {
                sqlite.execSQL("DROP TRIGGER IF EXISTS $trigger")
                sqlite.execSQL("DROP TABLE IF EXISTS $counter")
            }
        }
    }

    @Test
    fun dockEditingDispatchAndStaleProtectionSurviveRecreation() = runBlocking {
        withFixture { f ->
            val repository = VesnaApplication.graph(f.context).workspaceRepository
            val original = f.controller.state.value
            val dockIds = mutableListOf<Long>()
            try {
                repository.setDockGeometry(DockPages.MAX_CAPACITY, DockPages.MAX_PAGES)
                val expanded = awaitState(f.controller, "expanded dock geometry") {
                    it.dockCapacity == DockPages.MAX_CAPACITY && it.dockPageCount == DockPages.MAX_PAGES
                }
                val slot = (0 until DockPages.totalCapacity(DockPages.MAX_CAPACITY, DockPages.MAX_PAGES))
                    .firstOrNull { it !in expanded.dock.slots }
                assumeTrue("The dock needs one free physical slot", slot != null)
                val dockSlot = requireNotNull(slot)
                val id = f.db.workspaceItemDao().insert(WorkspaceItemEntity(
                    packageName = f.app.key.packageName, className = f.app.key.className,
                    userSerial = f.app.key.userSerial, container = Container.DOCK.name, cellIndex = dockSlot,
                ))
                dockIds.add(id)
                f.ids.add(id)
                awaitState(f.controller, "dock fixture") { it.dock.slots[dockSlot] == DockIdentity.App(id) }
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    val ui = PinEditor(scenario)
                    ui.openDock(dockSlot)
                    ui.click(f.context.getString(R.string.icon_swipe_up))
                    ui.chooseSwipeApp(f.app)
                    ui.setText("Dock alias")
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_down))
                    scenario.recreate()
                    ui.chooseSwipeApp(f.app)
                    ui.hideKeyboard()
                    ui.click(f.context.getString(R.string.icon_swipe_done))
                    awaitState(f.controller, "saved dock gestures") {
                        (it.dock.entryAt(dockSlot) as? DockEntry.App)?.pin?.let { pin ->
                            pin.id == id && pin.app.label == "Dock alias" &&
                                pin.swipeTarget == f.app.key && pin.swipeDownTarget == f.app.key
                        } == true
                    }
                    assertEquals("Dock alias", f.row(id)?.customLabel)
                    scenario.recreate()
                    val instrumentation = InstrumentationRegistry.getInstrumentation()
                    val monitor = instrumentation.addMonitor(f.app.key.className, null, true)
                    try {
                        ui.swipeDock(dockSlot, false)
                        await("Dock swipe up launches the assigned app") { monitor.hits > 0 }
                        var hits = monitor.hits
                        ui.swipeDock(dockSlot, true)
                        await("Dock swipe down launches the assigned app") { monitor.hits > hits }
                        ui.openDock(dockSlot)
                        ui.click(f.context.getString(R.string.icon_swipe_down))
                        ui.clickPicker(f.context.getString(R.string.icon_swipe_none))
                        ui.hideKeyboard()
                        ui.click(f.context.getString(R.string.icon_swipe_done))
                        awaitState(f.controller, "independently cleared dock down gesture") {
                            (it.dock.entryAt(dockSlot) as? DockEntry.App)?.pin?.let { pin ->
                                pin.id == id && pin.swipeTarget == f.app.key && pin.swipeDownTarget == null
                            } == true
                        }
                        hits = monitor.hits
                        ui.swipeDock(dockSlot, true)
                        instrumentation.waitForIdleSync()
                        assertEquals("An unbound dock gesture must not launch", hits, monitor.hits)
                        ui.swipeDock(dockSlot, false)
                        await("The independent dock up gesture still launches") { monitor.hits > hits }
                        ui.openDock(dockSlot)
                        ui.setText("Locked dock draft")
                        assertTrue(f.prefs.edit().putBoolean("workspace_layout_locked", true).commit())
                        await("Locking closes the dock editor") { ui.closed() }
                        assertEquals("Dock alias", f.row(id)?.customLabel)
                        assertTrue(f.prefs.edit().putBoolean("workspace_layout_locked", false).commit())
                        ui.openDock(dockSlot)
                        ui.setText("Stale dock draft")
                        var oldTile: android.view.View? = null
                        scenario.onActivity { activity ->
                            oldTile = activity.findViewById<DockView>(R.id.dock).getChildAt(DockPages.columnOf(dockSlot))
                        }
                        val replacement = f.db.withTransaction {
                            val row = requireNotNull(f.row(id))
                            f.db.workspaceItemDao().deleteById(id)
                            f.db.workspaceItemDao().insert(row.copy(id = 0))
                        }
                        dockIds.add(replacement)
                        f.ids.add(replacement)
                        awaitState(f.controller, "replacement dock identity") {
                            it.dock.slots[dockSlot] == DockIdentity.App(replacement)
                        }
                        await("Replacing the dock pin closes its editor") { ui.closed() }
                        assertEquals("Dock alias", f.row(replacement)?.customLabel)
                        hits = monitor.hits
                        scenario.onActivity {
                            requireNotNull(oldTile).performAccessibilityAction(R.id.folder_accessibility_swipe_up, null)
                        }
                        instrumentation.waitForIdleSync()
                        assertEquals("A stale dock tile must not launch", hits, monitor.hits)
                    } finally {
                        instrumentation.removeMonitor(monitor)
                    }
                }
            } finally {
                try {
                    dockIds.forEach { f.db.workspaceItemDao().deleteById(it) }
                } finally {
                    repository.setDockGeometry(original.dockCapacity, original.dockPageCount)
                }
            }
        }
    }

    @Test
    fun lockingMovingOrReplacingThePinDiscardsItsStaleEditor() = runBlocking {
        withFixture { f ->
            ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                f.selectPage()
                val ui = PinEditor(scenario)
                ui.open(0)
                ui.setText("Must not save while locked")
                assertTrue(f.prefs.edit().putBoolean("workspace_layout_locked", true).commit())
                await("Locking closes the pin editor") { ui.closed() }
                assertNull(f.row(f.firstId)?.customLabel)
                assertTrue(f.prefs.edit().putBoolean("workspace_layout_locked", false).commit())

                ui.open(0)
                ui.setText("Must not follow a moved pin")
                f.db.workspaceItemDao().updateWorkspacePosition(f.firstId, 2, f.pageId)
                f.awaitPin(2, f.firstId, f.app.label)
                await("Moving the pin closes the stale editor") { ui.closed() }
                assertNull(f.row(f.firstId)?.customLabel)
                f.db.workspaceItemDao().updateWorkspacePosition(f.firstId, 0, f.pageId)
                f.awaitPin(0, f.firstId, f.app.label)

                ui.open(0)
                ui.setText("Must not rename a replacement")
                val replacement = f.db.withTransaction {
                    val old = requireNotNull(f.row(f.firstId))
                    f.db.workspaceItemDao().deleteById(f.firstId)
                    f.db.workspaceItemDao().insert(old.copy(id = 0))
                }
                f.ids.add(replacement)
                f.awaitPin(0, replacement, f.app.label)
                await("Replacing a pin with the same app closes the deleted pin's editor") { ui.closed() }
                assertNull(f.row(f.firstId))
                assertNull(f.row(replacement)?.customLabel)
                assertNull(f.row(f.secondId)?.customLabel)
            }
        }
    }

    @Test
    fun workspaceMenuUsesHomeActionSettingsRatherThanDrawerSettings() = runBlocking {
        withFixture { f ->
            val preferences = PopupMenuPreferences(f.context)
            val keys = listOf(PopupMenuPreferences.UNINSTALL_HOME, PopupMenuPreferences.UNINSTALL_DRAWER,
                PopupMenuPreferences.STORE_HOME, PopupMenuPreferences.STORE_DRAWER, PopupMenuPreferences.HIDE_DRAWER)
            val saved = f.prefs.all.filterKeys { it in keys }
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val automation = instrumentation.uiAutomation
            fun visible(label: String): Boolean {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                return automation.windows.asSequence().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                    .mapNotNull { it.root }
                    .any { root -> root.findVisible { node ->
                        node.isClickable && (node.text?.toString() == label || node.contentDescription?.toString() == label)
                    } != null }
            }
            try {
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    f.awaitPin(0, f.firstId, f.app.label)
                    fun open(refreshProfile: Boolean = false) {
                        if (refreshProfile) {
                            await("The fixture app profile is eligible") {
                                var eligible = false
                                scenario.onActivity { activity ->
                                    eligible = f.app.key.userSerial in activity.findViewById<DrawerView>(R.id.drawer).eligibleProfileSerials
                                }
                                eligible
                            }
                        }
                        scenario.onActivity { activity ->
                            assertTrue(requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace)
                                .findChildForCell(0)).performLongClick())
                            if (refreshProfile) {
                                activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = { required ->
                                    drawerProfileAccess(f.context, required)
                                }
                            }
                        }
                        await("The workspace app menu opens") { visible(f.context.getString(R.string.menu_app_info)) }
                    }
                    fun dismiss() {
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        await("The workspace app menu closes") { !visible(f.context.getString(R.string.menu_app_info)) }
                    }
                    val uninstall = f.context.getString(R.string.menu_uninstall)
                    val store = f.context.getString(R.string.menu_play_store)
                    val hide = f.context.getString(R.string.menu_hide_drawer)
                    preferences.setActions(PopupActionVisibility(uninstallHome = false, uninstallDrawer = true,
                        storeHome = false, storeDrawer = true, hideDrawer = true))
                    open()
                    assertFalse(visible(uninstall))
                    assertFalse(visible(store))
                    assertFalse(visible(hide))
                    dismiss()
                    val actions = PopupAppActions(f.context)
                    val target = actions.target(f.app.key)
                    preferences.setActions(PopupActionVisibility(uninstallHome = true, uninstallDrawer = false,
                        storeHome = true, storeDrawer = false, hideDrawer = false))
                    open(refreshProfile = true)
                    assertEquals(target != null && actions.canUninstall(target), visible(uninstall))
                    assertEquals(target != null && actions.canOpenStore(target), visible(store))
                    assertFalse(visible(hide))
                    dismiss()
                    assertEquals(f.firstId, f.row(f.firstId)?.id)
                }
            } finally {
                f.prefs.edit().apply {
                    keys.forEach { remove(it) }
                    saved.forEach { (key, value) -> if (value is Boolean) putBoolean(key, value) }
                }.commit()
            }
        }
    }

    @Test
    fun workspacePopupMatchesPlainAppAndRetainsAccessibleMovement() = runBlocking {
        withFixture(useOwnApp = true) { f ->
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val automation = instrumentation.uiAutomation
            val popupPreferences = PopupMenuPreferences(f.context)
            val popupKeys = listOf(PopupMenuPreferences.UNINSTALL_HOME, PopupMenuPreferences.UNINSTALL_DRAWER,
                PopupMenuPreferences.STORE_HOME, PopupMenuPreferences.STORE_DRAWER, PopupMenuPreferences.HIDE_DRAWER,
                "badge_popup_content")
            val savedPreferences = f.prefs.all.filterKeys { it in popupKeys }
            var previousTouchMode: Boolean? = null
            var destinationPage: Long? = null
            var displacedDockItem: WorkspaceItemEntity? = null
            var displacedDockFolder: FolderEntity? = null
            try {
                popupPreferences.setActions(PopupActionVisibility(uninstallHome = false, uninstallDrawer = false,
                    storeHome = false, storeDrawer = false, hideDrawer = false))
                f.prefs.edit().putBoolean("badge_popup_content", false).commit()

                val widgetContent = requireNotNull(loadAppWidgetPicker(f.context, f.app.key))
                assertTrue("The app has real widgets, like Photos", widgetContent.widgets.isNotEmpty())
                assertTrue("The app publishes no shortcuts", f.controller.appActions(f.app).isEmpty())
                val graph = VesnaApplication.graph(f.context)
                val widgetHost = WidgetHostManager(f.context, graph.widgetDao)
                val provider = android.content.ComponentName(f.context, WidgetFixtureProvider::class.java)
                val widget = widgetContent.widgets.first { it.info.provider == provider }
                assertTrue(widgetContent.widgets.all {
                    it.info.provider.packageName == f.app.key.packageName && it.info.profile == android.os.Process.myUserHandle()
                })
                assertTrue(widgetContent.shortcuts.all {
                    it.componentName.packageName == f.app.key.packageName && it.user == android.os.Process.myUserHandle()
                })

                val beforeDock = f.controller.state.value
                val fillIds = mutableListOf<Long>()
                f.db.withTransaction {
                    for (page in 0 until beforeDock.dockPageCount) {
                        for (column in 0 until beforeDock.dockCapacity) {
                            val slot = DockPages.globalSlot(page, column, beforeDock.dockCapacity)
                            if (slot !in beforeDock.dock.slots) {
                                val id = f.db.workspaceItemDao().insert(WorkspaceItemEntity(
                                    packageName = f.app.key.packageName, className = f.app.key.className,
                                    userSerial = f.app.key.userSerial, container = Container.DOCK.name, cellIndex = slot,
                                ))
                                fillIds += id
                                f.ids += id
                            }
                        }
                    }
                    val pages = f.db.workspacePageDao()
                    destinationPage = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
                    if (fillIds.isEmpty()) {
                        when (val entry = beforeDock.dock.entryAt(0)) {
                            is DockEntry.App -> {
                                val item = f.db.workspaceItemDao().getAll().first { it.id == entry.pin.id }
                                displacedDockItem = item
                                f.db.workspaceItemDao().updatePlacement(item.id, Container.WORKSPACE.name, 1, requireNotNull(destinationPage))
                            }
                            is DockEntry.Folder -> {
                                val folder = requireNotNull(f.db.folderDao().getById(entry.folder.id))
                                displacedDockFolder = folder
                                f.db.folderDao().update(folder.copy(container = Container.WORKSPACE.name, cellIndex = 1, pageId = requireNotNull(destinationPage), exactX = null, exactY = null))
                            }
                            else -> throw AssertionError("The full dock slot has no entry")
                        }
                        val id = f.db.workspaceItemDao().insert(WorkspaceItemEntity(
                            packageName = f.app.key.packageName, className = f.app.key.className,
                            userSerial = f.app.key.userSerial, container = Container.DOCK.name, cellIndex = 0,
                        ))
                        fillIds += id
                        f.ids += id
                    }
                }
                val targetPage = requireNotNull(destinationPage)
                awaitState(f.controller, "full dock and destination page") { state ->
                    targetPage in state.pageIds && (0 until state.dockPageCount).all { page ->
                        (0 until state.dockCapacity).all { column ->
                            DockPages.globalSlot(page, column, state.dockCapacity) in state.dock.slots
                        }
                    }
                }

                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    scenario.onActivity { previousTouchMode = it.window.decorView.isInTouchMode }
                    instrumentation.setInTouchMode(true)
                    f.selectPage()
                    f.awaitPin(0, f.firstId, f.app.label)
                    f.awaitPin(1, f.secondId, f.app.label)

                    fun node(label: String): AccessibilityNodeInfo? {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        return automation.windows.asSequence()
                            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                            .mapNotNull { it.root }
                            .mapNotNull { root -> root.findVisible {
                                it.isClickable && (it.text?.toString() == label || it.contentDescription?.toString() == label)
                            } }.firstOrNull()
                    }
                    fun tile(cell: Int, action: (AppIconView) -> Unit) {
                        val pinId = if (cell == 0) f.firstId else f.secondId
                        await("Workspace pin $pinId is rendered in cell $cell") {
                            var ready = false
                            scenario.onActivity { activity ->
                                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                                val icon = workspace.findChildForCell(cell) as? AppIconView
                                if (icon != null && icon.isShown && (workspace.contentAt(cell) as? CellContent.App)?.pinId == pinId) {
                                    action(icon)
                                    ready = true
                                }
                            }
                            ready
                        }
                    }
                    fun open(cell: Int) {
                        tile(cell) { assertTrue(it.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null)) }
                        await("The real workspace popup opens") { node(f.context.getString(R.string.menu_app_info)) != null }
                    }
                    fun dismiss() {
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        await("The workspace popup closes") { node(f.context.getString(R.string.menu_app_info)) == null }
                    }
                    fun offered(id: Int): Boolean {
                        var found = false
                        tile(0) { found = it.createAccessibilityNodeInfo().actionList.any { action -> action.id == id } }
                        return found
                    }
                    suspend fun snapshot() = Triple(widgetHost.host().appWidgetIds.toSet(), graph.widgetDao.all().sortedBy { it.id }, f.db.workspaceItemDao().getAll().sortedBy { it.id })
                    suspend fun assertScopedPicker(before: Triple<Set<Int>, List<WidgetEntity>, List<WorkspaceItemEntity>>) {
                        var spans = 0 to 0
                        scenario.onActivity { spans = it.findViewById<WorkspaceView>(R.id.workspace).defaultWidgetSpans(widget.info) }
                        assertTrue(requireNotNull(node(f.context.getString(R.string.home_edit_widgets))).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        val widgetLabel = "${widget.widgetLabel}, ${spans.first} × ${spans.second}"
                        await("The scoped widget picker opens") { node(widgetLabel) != null }
                        scenario.onActivity { activity ->
                            val field = HomeActivity::class.java.getDeclaredField("appWidgetPicker").apply { isAccessible = true }
                            val picker = field.get(activity) as AppWidgetPickerDialog
                            fun findScrollView(view: android.view.View): android.widget.ScrollView? {
                                if (view is android.widget.ScrollView) return view
                                if (view is android.view.ViewGroup) {
                                    for (index in 0 until view.childCount) {
                                        findScrollView(view.getChildAt(index))?.let { return it }
                                    }
                                }
                                return null
                            }
                            val scroll = requireNotNull(findScrollView(requireNotNull(picker.window).decorView))
                            val container = scroll.getChildAt(0) as android.view.ViewGroup
                            val descriptions = (0 until container.childCount).map { container.getChildAt(it).contentDescription?.toString() }
                            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                            val expected = widgetContent.widgets.map { entry ->
                                val entrySpans = workspace.defaultWidgetSpans(entry.info)
                                "${entry.widgetLabel}, ${entrySpans.first} × ${entrySpans.second}"
                            }
                            assertTrue(descriptions.containsAll(expected))
                            assertEquals(widgetContent.widgets.size + widgetContent.shortcuts.size, descriptions.size)
                        }
                        assertEquals(before, snapshot())
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        await("The scoped widget picker closes") { node(widgetLabel) == null }
                        assertEquals(before, snapshot())
                    }

                    val workspaceBeforePicker = snapshot()
                    open(0)
                    assertTrue(node(f.context.getString(R.string.icon_swipe_edit)) != null)
                    assertTrue(node(f.context.getString(R.string.menu_remove)) != null)
                    val editBounds = android.graphics.Rect().also { requireNotNull(node(f.context.getString(R.string.icon_swipe_edit))).getBoundsInScreen(it) }
                    val infoBounds = android.graphics.Rect().also { requireNotNull(node(f.context.getString(R.string.menu_app_info))).getBoundsInScreen(it) }
                    val widgetBounds = android.graphics.Rect().also { requireNotNull(node(f.context.getString(R.string.home_edit_widgets))).getBoundsInScreen(it) }
                    val removeBounds = android.graphics.Rect().also { requireNotNull(node(f.context.getString(R.string.menu_remove))).getBoundsInScreen(it) }
                    val iconBounds = android.graphics.Rect()
                    tile(0) { requireNotNull(it.findViewById<android.view.View>(R.id.app_icon)).getGlobalVisibleRect(iconBounds) }
                    if (infoBounds.top >= iconBounds.bottom) {
                        assertTrue(editBounds.top < infoBounds.top && infoBounds.top < widgetBounds.top && widgetBounds.top < removeBounds.top)
                    } else {
                        assertTrue(removeBounds.top < widgetBounds.top && widgetBounds.top < infoBounds.top && infoBounds.top < editBounds.top)
                    }
                    assertNull(node(f.context.getString(R.string.menu_add_to_dock)))
                    assertNull(node(f.context.getString(R.string.menu_move_to_page)))
                    assertScopedPicker(workspaceBeforePicker)
                    val editor = PinEditor(scenario)
                    editor.open(0)
                    editor.hideKeyboard()
                    editor.click(f.context.getString(R.string.icon_swipe_done))
                    editor.awaitClosed("Saving the unchanged editor returns to Home")
                    assertNull(f.row(f.firstId)?.customLabel)

                    assertFalse("Full dock must not advertise an impossible action",
                        offered(R.id.workspace_accessibility_add_to_dock))
                    assertTrue("Other pages remain accessible without dragging",
                        offered(R.id.workspace_accessibility_move_to_page))
                    assertTrue(f.prefs.edit().putBoolean("workspace_layout_locked", true).commit())
                    await("Locking removes the page-move action") { !offered(R.id.workspace_accessibility_move_to_page) }
                    open(0)
                    assertNull(node(f.context.getString(R.string.home_edit_widgets)))
                    dismiss()
                    tile(0) { assertFalse(it.performAccessibilityAction(R.id.workspace_accessibility_move_to_page, null)) }
                    assertTrue(f.prefs.edit().putBoolean("workspace_layout_locked", false).commit())
                    await("Unlocking restores the page-move action") { offered(R.id.workspace_accessibility_move_to_page) }
                    tile(0) { assertTrue(it.performAccessibilityAction(R.id.workspace_accessibility_move_to_page, null)) }
                    val targetIndex = f.controller.state.value.pageIds.indexOf(targetPage) + 1
                    val targetLabel = f.context.getString(R.string.workspace_page_number, targetIndex)
                    await("The accessible page chooser opens") { node(targetLabel) != null }
                    assertTrue(requireNotNull(node(targetLabel)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    withTimeoutOrNull(10_000) {
                        while (f.row(f.firstId)?.pageId != targetPage) delay(30)
                        true
                    } ?: throw AssertionError("Accessible page move did not move the pin")
                    f.db.workspaceItemDao().updateWorkspacePosition(f.firstId, 0, f.pageId)
                    f.awaitPin(0, f.firstId, f.app.label)

                    if (fillIds.isNotEmpty()) {
                        f.db.workspaceItemDao().deleteById(fillIds.first())
                        await("A free dock slot is exposed") { offered(R.id.workspace_accessibility_add_to_dock) }
                        val beforeIds = f.db.workspaceItemDao().getAll().map { it.id }.toSet()
                        tile(0) { assertTrue(it.performAccessibilityAction(R.id.workspace_accessibility_add_to_dock, null)) }
                        val addedId = withTimeoutOrNull(10_000) {
                            var addedId: Long? = null
                            while (addedId == null) {
                                addedId = f.db.workspaceItemDao().getAll().firstOrNull {
                                    it.id !in beforeIds && it.container == Container.DOCK.name && it.packageName == f.app.key.packageName
                                }?.id
                                if (addedId == null) delay(30)
                            }
                            addedId
                        } ?: throw AssertionError("Accessible add to dock did not add the pin")
                        f.ids += addedId
                        fillIds += addedId
                    }

                    await("Home window regains focus before keyboard navigation") {
                        var focused = false
                        scenario.onActivity { activity -> focused = activity.window.decorView.hasWindowFocus() }
                        focused
                    }
                    instrumentation.setInTouchMode(false)
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_TAB)
                    tile(0) {
                        assertFalse("Keyboard navigation must leave touch mode", it.isInTouchMode)
                        assertTrue(it.requestFocus())
                        assertTrue(it.isFocused)
                    }
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_MENU)
                    await("Keyboard opens the workspace popup") { node(f.context.getString(R.string.menu_app_info)) != null }
                    assertTrue("The keyboard menu retains page movement", node(f.context.getString(R.string.menu_move_to_page)) != null)
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                    await("Keyboard focus reaches the popup") {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        automation.windows.asSequence().mapNotNull { it.root }.any { root ->
                            root.findVisible { it.isFocused && it.className?.toString() == "android.widget.ListView" } != null
                        }
                    }
                    val moveLabel = f.context.getString(R.string.menu_move_to_page)
                    var selected = false
                    repeat(8) {
                        if (node(moveLabel)?.isSelected == true || node(moveLabel)?.isFocused == true) {
                            selected = true
                        } else if (!selected) {
                            instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
                        }
                    }
                    assertTrue("Keyboard must reach Move to page", selected)
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER)
                    await("Keyboard opens the page chooser") { node(targetLabel) != null }
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    await("The page chooser closes") { node(targetLabel) == null }
                    instrumentation.setInTouchMode(true)
                    open(1)
                    assertTrue(requireNotNull(node(f.context.getString(R.string.menu_remove)))
                        .performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    withTimeoutOrNull(10_000) {
                        while (f.row(f.secondId) != null) delay(30)
                        true
                    } ?: throw AssertionError("Remove did not remove the selected workspace pin")
                    assertEquals(f.firstId, f.row(f.firstId)?.id)

                    val dockRow = requireNotNull(f.db.workspaceItemDao().getAll().firstOrNull { it.id in fillIds && it.container == Container.DOCK.name })
                    val dockSlot = dockRow.cellIndex
                    scenario.onActivity { activity ->
                        activity.findViewById<DockView>(R.id.dock).showPage(DockPages.pageOf(dockSlot))
                    }
                    await("The dock tile is visible") {
                        var shown = false
                        scenario.onActivity { activity ->
                            val dock = activity.findViewById<DockView>(R.id.dock)
                            shown = dock.currentPage == DockPages.pageOf(dockSlot) &&
                                dock.getChildAt(DockPages.columnOf(dockSlot))?.isShown == true
                        }
                        shown
                    }
                    val dockBeforePicker = snapshot()
                    val dockIconBounds = android.graphics.Rect()
                    scenario.onActivity { activity ->
                        val dock = activity.findViewById<DockView>(R.id.dock)
                        val dockTile = requireNotNull(dock.getChildAt(DockPages.columnOf(dockSlot)))
                        requireNotNull(dockTile.findViewById<android.view.View>(R.id.app_icon))
                            .getGlobalVisibleRect(dockIconBounds)
                        assertTrue(dockTile.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                    }
                    await("The real dock popup opens") { node(f.context.getString(R.string.menu_app_info)) != null }
                    assertTrue(node(f.context.getString(R.string.icon_swipe_edit)) != null)
                    assertTrue(node(f.context.getString(R.string.menu_remove)) != null)
                    val dockEditBounds = android.graphics.Rect().also { requireNotNull(node(f.context.getString(R.string.icon_swipe_edit))).getBoundsInScreen(it) }
                    val dockInfoBounds = android.graphics.Rect().also { requireNotNull(node(f.context.getString(R.string.menu_app_info))).getBoundsInScreen(it) }
                    val dockWidgetBounds = android.graphics.Rect().also { requireNotNull(node(f.context.getString(R.string.home_edit_widgets))).getBoundsInScreen(it) }
                    val dockRemoveBounds = android.graphics.Rect().also { requireNotNull(node(f.context.getString(R.string.menu_remove))).getBoundsInScreen(it) }
                    if (dockInfoBounds.top >= dockIconBounds.bottom) {
                        assertTrue(dockEditBounds.top < dockInfoBounds.top && dockInfoBounds.top < dockWidgetBounds.top && dockWidgetBounds.top < dockRemoveBounds.top)
                    } else {
                        assertTrue(dockRemoveBounds.top < dockWidgetBounds.top && dockWidgetBounds.top < dockInfoBounds.top && dockInfoBounds.top < dockEditBounds.top)
                    }
                    assertScopedPicker(dockBeforePicker)
                }
            } finally {
                try {
                    try {
                        previousTouchMode?.let { instrumentation.setInTouchMode(it) }
                    } finally {
                        destinationPage?.let { page ->
                            if (f.row(f.firstId)?.pageId == page) {
                                f.db.workspaceItemDao().updateWorkspacePosition(f.firstId, 0, f.pageId)
                            }
                            if (displacedDockItem != null || displacedDockFolder != null) {
                                f.db.withTransaction {
                                    val cells = listOfNotNull(displacedDockItem?.cellIndex, displacedDockFolder?.cellIndex).toSet()
                                    f.db.workspaceItemDao().getAll().filter {
                                        it.id in f.ids && it.container == Container.DOCK.name && it.cellIndex in cells
                                    }.forEach { f.db.workspaceItemDao().deleteById(it.id) }
                                    displacedDockItem?.let {
                                        f.db.workspaceItemDao().updatePlacement(it.id, it.container, it.cellIndex, it.pageId, it.exactX, it.exactY)
                                    }
                                    displacedDockFolder?.let { f.db.folderDao().update(it) }
                                }
                            }
                            f.db.workspacePageDao().deleteIfEmpty(page)
                        }
                    }
                } finally {
                    f.prefs.edit().apply {
                        popupKeys.forEach { remove(it) }
                        savedPreferences.forEach { (key, value) -> if (value is Boolean) putBoolean(key, value) }
                    }.commit()
                }
            }
        }
    }

    @Test
    fun workspacePopupForAppWithoutWidgetsOrPublishedShortcutsHasOnlyPrimaryActions() = runBlocking {
        withFixture(usePlainApp = true) { f ->
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val automation = instrumentation.uiAutomation
            assertTrue(requireNotNull(loadAppWidgetPicker(f.context, f.app.key)).isEmpty)
            assertTrue(f.controller.appActions(f.app).isEmpty())
            val prefs = PopupMenuPreferences(f.context)
            val keys = listOf(PopupMenuPreferences.UNINSTALL_HOME, PopupMenuPreferences.UNINSTALL_DRAWER,
                PopupMenuPreferences.STORE_HOME, PopupMenuPreferences.STORE_DRAWER, PopupMenuPreferences.HIDE_DRAWER,
                "badge_popup_content")
            val saved = f.prefs.all.filterKeys { it in keys }
            var previousTouchMode: Boolean? = null
            try {
                prefs.setActions(PopupActionVisibility(uninstallHome = false, uninstallDrawer = false,
                    storeHome = false, storeDrawer = false, hideDrawer = false))
                f.prefs.edit().putBoolean("badge_popup_content", false).commit()
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    scenario.onActivity { previousTouchMode = it.window.decorView.isInTouchMode }
                    instrumentation.setInTouchMode(true)
                    f.selectPage()
                    f.awaitPin(0, f.firstId, f.app.label)
                    await("The rendered pin offers its long-click action") {
                        var ready = false
                        scenario.onActivity { activity ->
                            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                            val tile = workspace.findChildForCell(0)
                            ready = (workspace.contentAt(0) as? CellContent.App)?.pinId == f.firstId &&
                                tile?.isShown == true && tile.hasWindowFocus() && tile.isEnabled &&
                                !activity.findViewById<DrawerView>(R.id.drawer).profileAccessPending &&
                                tile.createAccessibilityNodeInfo().actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK }
                        }
                        ready
                    }
                    scenario.onActivity { activity ->
                        assertTrue(requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(0))
                            .performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                    }
                    fun node(label: String): AccessibilityNodeInfo? {
                        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                        return automation.windows.asSequence().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                            .mapNotNull { it.root }.mapNotNull { root -> root.findVisible {
                                it.isClickable && (it.text?.toString() == label || it.contentDescription?.toString() == label)
                            } }.firstOrNull()
                    }
                    await("The real workspace popup opens") { node(f.context.getString(R.string.menu_app_info)) != null }
                    assertTrue(node(f.context.getString(R.string.icon_swipe_edit)) != null)
                    assertTrue(node(f.context.getString(R.string.menu_remove)) != null)
                    assertNull(node(f.context.getString(R.string.home_edit_widgets)))
                    assertNull(node(f.context.getString(R.string.menu_add_to_dock)))
                    assertNull(node(f.context.getString(R.string.menu_move_to_page)))
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                }
            } finally {
                previousTouchMode?.let { instrumentation.setInTouchMode(it) }
                f.prefs.edit().apply {
                    keys.forEach { remove(it) }
                    saved.forEach { (key, value) -> if (value is Boolean) putBoolean(key, value) }
                }.commit()
            }
        }
    }

    @Test
    fun publishedShortcutCanLaunchDragAndPinFromRealHomeAndDockMenus() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val launcher = context.getSystemService(android.content.pm.LauncherApps::class.java)
        assumeTrue("Android requires the launcher role to query published shortcuts", launcher.hasShortcutHostPermission())
        val shortcuts = context.getSystemService(android.content.pm.ShortcutManager::class.java)
        val publisher = android.content.ComponentName(context, HomeActivity::class.java)
        val used = (shortcuts.dynamicShortcuts + shortcuts.manifestShortcuts).count { it.activity == publisher }
        assumeTrue("The publisher needs one unused shortcut slot", used < shortcuts.maxShortcutCountPerActivity)
        val id = "vesna_popup_${SystemClock.uptimeMillis()}"
        val label = "Popup action $id"
        val shortcut = android.content.pm.ShortcutInfo.Builder(context, id)
            .setActivity(publisher)
            .setShortLabel(label)
            .setIntent(Intent(context, dev.vladon.vesna.launcher.settings.SettingsActivity::class.java)
                .setAction(Intent.ACTION_VIEW))
            .build()
        assertTrue(shortcuts.addDynamicShortcuts(listOf(shortcut)))
        try {
            withFixture(useOwnApp = true) { f ->
                val action = withTimeoutOrNull(10_000) {
                    var found: LauncherApp? = null
                    while (found == null) {
                        found = f.controller.appActions(f.app).firstOrNull { it.key.shortcutId == id }
                        if (found == null) delay(50)
                    }
                    found
                } ?: throw AssertionError("The real published shortcut was not discovered")
                val popupPrefs = PopupMenuPreferences(context)
                val keys = listOf(PopupMenuPreferences.UNINSTALL_HOME, PopupMenuPreferences.UNINSTALL_DRAWER,
                    PopupMenuPreferences.STORE_HOME, PopupMenuPreferences.STORE_DRAWER, PopupMenuPreferences.HIDE_DRAWER,
                    "badge_popup_content")
                val saved = f.prefs.all.filterKeys { it in keys }
                val originalDock = f.controller.state.value
                val repository = VesnaApplication.graph(context).workspaceRepository
                var dockId: Long? = null
                var edgePageId: Long? = null
                var previousTouchMode: Boolean? = null
                try {
                    popupPrefs.setActions(PopupActionVisibility(uninstallHome = false, uninstallDrawer = false,
                        storeHome = false, storeDrawer = false, hideDrawer = false))
                    f.prefs.edit().putBoolean("badge_popup_content", false).commit()
                    repository.setDockGeometry(DockPages.MAX_CAPACITY, DockPages.MAX_PAGES)
                    val expanded = awaitState(f.controller, "expanded dock") {
                        it.dockCapacity == DockPages.MAX_CAPACITY && it.dockPageCount == DockPages.MAX_PAGES
                    }
                    val slot = (0 until DockPages.MAX_PAGES).asSequence().flatMap { page ->
                        (0 until DockPages.MAX_CAPACITY).asSequence().map { column ->
                            DockPages.globalSlot(page, column, DockPages.MAX_CAPACITY)
                        }
                    }.firstOrNull { it !in expanded.dock.slots }
                    assumeTrue("The dock needs a free slot", slot != null)
                    val dockSlot = requireNotNull(slot)
                    dockId = f.db.workspaceItemDao().insert(WorkspaceItemEntity(
                        packageName = f.app.key.packageName, className = f.app.key.className,
                        userSerial = f.app.key.userSerial, container = Container.DOCK.name, cellIndex = dockSlot,
                    ))
                    f.ids += requireNotNull(dockId)
                    awaitState(f.controller, "published shortcut's dock source") {
                        it.dock.slots[dockSlot] == DockIdentity.App(requireNotNull(dockId))
                    }
                    edgePageId = f.db.workspacePageDao().insert(
                        WorkspacePageEntity(rank = f.db.workspacePageDao().getAll().last().rank + 1),
                    )
                    awaitState(f.controller, "temporary edge page") { edgePageId in it.pageIds }

                    ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                        val automation = instrumentation.uiAutomation
                        scenario.onActivity { previousTouchMode = it.window.decorView.isInTouchMode }
                        instrumentation.setInTouchMode(true)
                        f.selectPage()
                        f.awaitPin(0, f.firstId, f.app.label)
                        fun node(text: String): AccessibilityNodeInfo? {
                            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                            return automation.windows.asSequence().filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                                .mapNotNull { it.root }.mapNotNull { root -> root.findVisible {
                                    it.isClickable && (it.text?.toString() == text || it.contentDescription?.toString() == text)
                                } }.firstOrNull()
                        }
                        fun openWorkspace() {
                            scenario.onActivity { activity ->
                                assertTrue(requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(0))
                                    .performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                            }
                            await("The published workspace shortcut appears") { node(label) != null }
                        }
                        fun assertStrip() {
                            for (item in listOf(R.string.menu_remove, R.string.home_edit_widgets, R.string.menu_app_info, R.string.icon_swipe_edit)) {
                                assertTrue("Missing shortcut strip action ${context.getString(item)}", node(context.getString(item)) != null)
                            }
                        }

                        openWorkspace()
                        assertStrip()
                        val monitor = instrumentation.addMonitor(dev.vladon.vesna.launcher.settings.SettingsActivity::class.java.name, null, false)
                        try {
                            assertTrue(requireNotNull(node(label)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                            val launched = monitor.waitForActivityWithTimeout(10_000)
                                ?: throw AssertionError("Tapping the published shortcut did not launch Settings")
                            instrumentation.runOnMainSync { launched.finish() }
                        } finally {
                            instrumentation.removeMonitor(monitor)
                        }
                        await("Home regains focus after launching the shortcut") {
                            var focused = false
                            scenario.onActivity { focused = it.hasWindowFocus() }
                            focused
                        }

                        openWorkspace()
                        val start = android.graphics.Rect().also { requireNotNull(node(label)).getBoundsInScreen(it) }
                        var dropX = 0f
                        var dropY = 0f
                        scenario.onActivity { activity ->
                            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                            val location = IntArray(2)
                            workspace.getLocationOnScreen(location)
                            outer@ for (y in 20 until workspace.height step 20) {
                                for (x in 20 until workspace.width step 20) {
                                    val cell = workspace.cellAtLocal(x.toFloat(), y.toFloat()) ?: continue
                                    if (workspace.contentAt(cell) == null && !workspace.isCellReserved(cell)) {
                                        dropX = location[0] + x.toFloat()
                                        dropY = location[1] + y.toFloat()
                                        break@outer
                                    }
                                }
                            }
                        }
                        assertTrue("A free drop target is needed", dropX > 0f && dropY > 0f)
                        val downTime = SystemClock.uptimeMillis()
                        fun touch(actionCode: Int, x: Float, y: Float) {
                            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), actionCode, x, y, 0)
                            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                            try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
                        }
                        touch(MotionEvent.ACTION_DOWN, start.centerX().toFloat(), start.centerY().toFloat())
                        try {
                            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 250)
                            await("Long-press starts shortcut drag") { node(label) == null }
                            for (step in 1..10) {
                                val fraction = step / 10f
                                touch(MotionEvent.ACTION_MOVE,
                                    start.centerX() + (dropX - start.centerX()) * fraction,
                                    start.centerY() + (dropY - start.centerY()) * fraction)
                                SystemClock.sleep(30)
                            }
                        } finally {
                            touch(MotionEvent.ACTION_UP, dropX, dropY)
                        }
                        val dragged = withTimeoutOrNull(10_000) {
                            var row: WorkspaceItemEntity? = null
                            while (row == null) {
                                row = f.db.workspaceItemDao().getAll().firstOrNull { it.shortcutId == id && it.pageId == f.pageId }
                                if (row == null) delay(30)
                            }
                            row
                        } ?: throw AssertionError("Dragging the shortcut did not pin it to the workspace")
                        f.ids += dragged.id
                        f.controller.removeFromWorkspace(action, dragged.cellIndex, f.pageId, dragged.id)
                        withTimeoutOrNull(10_000) {
                            while (f.row(dragged.id) != null) delay(30)
                            true
                        } ?: throw AssertionError("The dragged shortcut was not removed")

                        openWorkspace()
                        val edgeStart = android.graphics.Rect().also { requireNotNull(node(label)).getBoundsInScreen(it) }
                        var edgeX = 0f
                        var edgeY = 0f
                        scenario.onActivity { activity ->
                            val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                            val location = IntArray(2)
                            workspace.getLocationOnScreen(location)
                            edgeX = location[0] + if (workspace.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) 2f
                                else workspace.width - 2f
                            edgeY = location[1] + workspace.height / 2f
                        }
                        val edgeDownTime = SystemClock.uptimeMillis()
                        fun edgeTouch(actionCode: Int, x: Float, y: Float) {
                            val event = MotionEvent.obtain(edgeDownTime, SystemClock.uptimeMillis(), actionCode, x, y, 0)
                            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                            try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
                        }
                        var edgeDropX = edgeX
                        var edgeDropY = edgeY
                        edgeTouch(MotionEvent.ACTION_DOWN, edgeStart.centerX().toFloat(), edgeStart.centerY().toFloat())
                        try {
                            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 250)
                            await("Long-press starts the edge drag") { node(label) == null }
                            for (step in 1..10) {
                                val fraction = step / 10f
                                edgeTouch(MotionEvent.ACTION_MOVE,
                                    edgeStart.centerX() + (edgeX - edgeStart.centerX()) * fraction,
                                    edgeStart.centerY() + (edgeY - edgeStart.centerY()) * fraction)
                                SystemClock.sleep(30)
                            }
                            await("The drag previews the adjacent empty page") {
                                var rendered = false
                                scenario.onActivity { activity ->
                                    rendered = activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(0) == null
                                }
                                val state = f.controller.state.value
                                state.isDragPagePreview && state.activePageId == edgePageId && rendered
                            }
                            scenario.onActivity { activity ->
                                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                                val location = IntArray(2)
                                workspace.getLocationOnScreen(location)
                                outer@ for (y in 20 until workspace.height step 20) {
                                    for (x in 20 until workspace.width step 20) {
                                        if (workspace.cellAtLocal(x.toFloat(), y.toFloat()) == 0) {
                                            edgeDropX = location[0] + x.toFloat()
                                            edgeDropY = location[1] + y.toFloat()
                                            break@outer
                                        }
                                    }
                                }
                            }
                            edgeTouch(MotionEvent.ACTION_MOVE, edgeDropX, edgeDropY)
                        } finally {
                            edgeTouch(MotionEvent.ACTION_UP, edgeDropX, edgeDropY)
                        }
                        val edgePin = withTimeoutOrNull(10_000) {
                            var row: WorkspaceItemEntity? = null
                            while (row == null) {
                                row = f.db.workspaceItemDao().getAll().firstOrNull { it.shortcutId == id && it.pageId == edgePageId }
                                if (row == null) delay(30)
                            }
                            row
                        } ?: throw AssertionError("The shortcut did not land on the previewed page")
                        f.ids += edgePin.id
                        f.controller.removeFromWorkspace(action, edgePin.cellIndex, requireNotNull(edgePageId), edgePin.id)
                        withTimeoutOrNull(10_000) {
                            while (f.row(edgePin.id) != null) delay(30)
                            true
                        } ?: throw AssertionError("The edge-dropped shortcut was not removed")
                        f.controller.selectWorkspacePage(f.pageId)
                        awaitState(f.controller, "returning after the edge drop") { it.activePageId == f.pageId && !it.isDragPagePreview }
                        f.awaitPin(0, f.firstId, f.app.label)

                        openWorkspace()
                        val shortcutNode = requireNotNull(node(label))
                        assertTrue(shortcutNode.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK })
                        assertTrue(shortcutNode.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
                        val addToHome = context.getString(R.string.menu_add_to_home)
                        await("Accessible shortcut options appear") { node(addToHome) != null }
                        assertTrue(requireNotNull(node(addToHome)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        val accessiblePin = withTimeoutOrNull(10_000) {
                            var row: WorkspaceItemEntity? = null
                            while (row == null) {
                                row = f.db.workspaceItemDao().getAll().firstOrNull { it.shortcutId == id && it.pageId == f.pageId }
                                if (row == null) delay(30)
                            }
                            row
                        } ?: throw AssertionError("Accessible Add to Home did not pin the shortcut")
                        f.ids += accessiblePin.id
                        f.controller.removeFromWorkspace(action, accessiblePin.cellIndex, f.pageId, accessiblePin.id)
                        withTimeoutOrNull(10_000) {
                            while (f.row(accessiblePin.id) != null) delay(30)
                            true
                        } ?: throw AssertionError("The accessible shortcut was not removed")

                        scenario.onActivity { activity ->
                            val dock = activity.findViewById<DockView>(R.id.dock)
                            dock.showPage(DockPages.pageOf(dockSlot))
                        }
                        await("The dock source is visible") {
                            var shown = false
                            scenario.onActivity { activity ->
                                val dock = activity.findViewById<DockView>(R.id.dock)
                                shown = dock.currentPage == DockPages.pageOf(dockSlot) &&
                                    dock.getChildAt(DockPages.columnOf(dockSlot))?.isShown == true
                            }
                            shown
                        }
                        scenario.onActivity { activity ->
                            val dock = activity.findViewById<DockView>(R.id.dock)
                            assertTrue(requireNotNull(dock.getChildAt(DockPages.columnOf(dockSlot)))
                                .performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                        }
                        await("The published dock shortcut appears") { node(label) != null }
                        assertStrip()
                        val dockStart = android.graphics.Rect().also { requireNotNull(node(label)).getBoundsInScreen(it) }
                        val dockDownTime = SystemClock.uptimeMillis()
                        fun dockTouch(actionCode: Int, x: Float, y: Float) {
                            val event = MotionEvent.obtain(dockDownTime, SystemClock.uptimeMillis(), actionCode, x, y, 0)
                            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                            try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
                        }
                        dockTouch(MotionEvent.ACTION_DOWN, dockStart.centerX().toFloat(), dockStart.centerY().toFloat())
                        try {
                            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 250)
                            await("Long-press starts the dock shortcut drag") { node(label) == null }
                            scenario.onActivity { it.findViewById<DockView>(R.id.dock).refreshNotificationDots() }
                            for (step in 1..10) {
                                val fraction = step / 10f
                                dockTouch(MotionEvent.ACTION_MOVE,
                                    dockStart.centerX() + (dropX - dockStart.centerX()) * fraction,
                                    dockStart.centerY() + (dropY - dockStart.centerY()) * fraction)
                                SystemClock.sleep(30)
                            }
                        } finally {
                            dockTouch(MotionEvent.ACTION_UP, dropX, dropY)
                        }
                        val dockDragged = withTimeoutOrNull(10_000) {
                            var row: WorkspaceItemEntity? = null
                            while (row == null) {
                                row = f.db.workspaceItemDao().getAll().firstOrNull { it.shortcutId == id && it.pageId == f.pageId }
                                if (row == null) delay(30)
                            }
                            row
                        } ?: throw AssertionError("A dock rebind cancelled a valid shortcut drag")
                        f.ids += dockDragged.id
                        f.controller.removeFromWorkspace(action, dockDragged.cellIndex, f.pageId, dockDragged.id)
                        withTimeoutOrNull(10_000) {
                            while (f.row(dockDragged.id) != null) delay(30)
                            true
                        } ?: throw AssertionError("The dock-dragged shortcut was not removed")
                        scenario.onActivity { activity ->
                            val dock = activity.findViewById<DockView>(R.id.dock)
                            assertTrue(requireNotNull(dock.getChildAt(DockPages.columnOf(dockSlot)))
                                .performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                        }
                        await("The dock shortcut menu reopens after rebinding") { node(label) != null }
                        assertStrip()
                        val folderStart = android.graphics.Rect().also { requireNotNull(node(label)).getBoundsInScreen(it) }
                        var folderX = 0f
                        var folderY = 0f
                        scenario.onActivity { activity ->
                            val dock = activity.findViewById<DockView>(R.id.dock)
                            val tile = requireNotNull(dock.getChildAt(DockPages.columnOf(dockSlot)))
                            val location = IntArray(2)
                            tile.getLocationOnScreen(location)
                            folderX = location[0] + tile.width / 2f
                            folderY = location[1] + tile.height / 2f
                        }
                        val folderDownTime = SystemClock.uptimeMillis()
                        fun folderTouch(actionCode: Int, x: Float, y: Float) {
                            val event = MotionEvent.obtain(folderDownTime, SystemClock.uptimeMillis(), actionCode, x, y, 0)
                            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                            try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
                        }
                        folderTouch(MotionEvent.ACTION_DOWN, folderStart.centerX().toFloat(), folderStart.centerY().toFloat())
                        try {
                            SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 250)
                            await("Long-press starts a shortcut drag into the dock") { node(label) == null }
                            for (step in 1..10) {
                                val fraction = step / 10f
                                folderTouch(MotionEvent.ACTION_MOVE,
                                    folderStart.centerX() + (folderX - folderStart.centerX()) * fraction,
                                    folderStart.centerY() + (folderY - folderStart.centerY()) * fraction)
                                SystemClock.sleep(30)
                            }
                        } finally {
                            folderTouch(MotionEvent.ACTION_UP, folderX, folderY)
                        }
                        val grouped = withTimeoutOrNull(10_000) {
                            var row: WorkspaceItemEntity? = null
                            while (row == null) {
                                row = f.db.workspaceItemDao().getAll().firstOrNull { it.shortcutId == id && it.folderId != null }
                                if (row == null) delay(30)
                            }
                            row
                        } ?: throw AssertionError("The dock target did not receive the shortcut")
                        val folderId = requireNotNull(grouped.folderId)
                        val folder = requireNotNull(f.db.folderDao().getById(folderId))
                        assertEquals(Container.DOCK.name, folder.container)
                        assertEquals(dockSlot, folder.cellIndex)
                        assertEquals(folderId, requireNotNull(f.row(requireNotNull(dockId))).folderId)
                        assertEquals(dev.vladon.vesna.launcher.workspace.FolderRemovalResult.REMOVED,
                            f.controller.removeFromFolder(grouped.id, folderId, f.pageId))
                        val promoted = requireNotNull(f.row(grouped.id))
                        f.ids += promoted.id
                        f.controller.removeFromWorkspace(action, promoted.cellIndex, f.pageId, promoted.id)
                        withTimeoutOrNull(10_000) {
                            while (f.row(promoted.id) != null) delay(30)
                            true
                        } ?: throw AssertionError("The grouped shortcut was not removed")
                        awaitState(f.controller, "dock source restored after grouping") {
                            it.dock.slots[dockSlot] == DockIdentity.App(requireNotNull(dockId))
                        }
                        await("The restored dock app tile is ready") {
                            var ready = false
                            scenario.onActivity { activity ->
                                val dock = activity.findViewById<DockView>(R.id.dock)
                                val child = dock.getChildAt(DockPages.columnOf(dockSlot))
                                ready = child != null && child.isAttachedToWindow && child.isShown &&
                                    child.contentDescription?.toString()?.contains(f.app.label) == true
                            }
                            ready
                        }
                        scenario.onActivity { activity ->
                            val dock = activity.findViewById<DockView>(R.id.dock)
                            assertTrue(requireNotNull(dock.getChildAt(DockPages.columnOf(dockSlot)))
                                .performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                        }
                        await("The dock shortcut menu reopens after grouping") { node(label) != null }
                        assertStrip()
                        val widget = requireNotNull(loadAppWidgetPicker(context, f.app.key)).widgets.first()
                        var spanX = 0
                        var spanY = 0
                        scenario.onActivity {
                            val spans = it.findViewById<WorkspaceView>(R.id.workspace).defaultWidgetSpans(widget.info)
                            spanX = spans.first
                            spanY = spans.second
                        }
                        val widgetManager = android.appwidget.AppWidgetManager.getInstance(context)
                        val allocatedIds = widgetManager.getAppWidgetIds(widget.info.provider).toSet()
                        assertTrue(requireNotNull(node(context.getString(R.string.home_edit_widgets)))
                            .performAction(AccessibilityNodeInfo.ACTION_CLICK))
                        val widgetDescription = "${widget.widgetLabel}, ${spanX} × ${spanY}"
                        await("The widget row appears") { node(widgetDescription) != null }
                        f.db.workspaceItemDao().deleteById(requireNotNull(dockId))
                        await("The widget row closes when its dock source becomes stale") { node(widgetDescription) == null }
                        assertEquals(allocatedIds, widgetManager.getAppWidgetIds(widget.info.provider).toSet())
                    }
                } finally {
                    try {
                        try {
                            previousTouchMode?.let { instrumentation.setInTouchMode(it) }
                        } finally {
                            val folderRows = f.db.workspaceItemDao().getAll().filter { it.shortcutId == id && it.folderId != null }
                            for (row in folderRows) {
                                assertEquals(
                                    dev.vladon.vesna.launcher.workspace.FolderRemovalResult.REMOVED,
                                    f.controller.removeFromFolder(row.id, requireNotNull(row.folderId), f.pageId),
                                )
                            }
                            val remaining = f.db.workspaceItemDao().getAll().filter { it.shortcutId == id && it.pageId != null }
                            for (row in remaining) {
                                f.ids += row.id
                                f.controller.removeFromWorkspace(action, row.cellIndex, requireNotNull(row.pageId), row.id)
                                withTimeoutOrNull(10_000) {
                                    while (f.row(row.id) != null) delay(30)
                                    true
                                } ?: throw AssertionError("The fixture shortcut could not be removed")
                            }
                            edgePageId?.let { page ->
                                f.controller.selectWorkspacePage(f.pageId)
                                awaitState(f.controller, "returning to the fixture page") { it.activePageId == f.pageId }
                                f.db.workspacePageDao().deleteIfEmpty(page)
                                awaitState(f.controller, "removing the temporary edge page") { page !in it.pageIds }
                            }
                        }
                    } finally {
                        try {
                            try {
                                dockId?.let { f.db.workspaceItemDao().deleteById(it) }
                            } finally {
                                repository.setDockGeometry(originalDock.dockCapacity, originalDock.dockPageCount)
                            }
                        } finally {
                            f.prefs.edit().apply {
                                keys.forEach { remove(it) }
                                saved.forEach { (key, value) -> if (value is Boolean) putBoolean(key, value) }
                            }.commit()
                        }
                    }
                }
            }
        } finally {
            shortcuts.removeDynamicShortcuts(listOf(id))
        }
    }

    @Test
    fun folderWidgetMenusAreProviderScopedAndBackDoesNotModifyEitherContainer() = runBlocking {
        for (dockFolder in listOf(false, true)) {
            for (theme in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) {
                withFolderWidgetFixture(dockFolder, theme) { f, scenario, ui, folderId, slot, shortcutPin ->
                    val instrumentation = InstrumentationRegistry.getInstrumentation()
                    val content = requireNotNull(loadAppWidgetPicker(f.context, f.app.key))
                    assertTrue(content.widgets.isNotEmpty())
                    assertTrue("A provider does not require published shortcuts", f.controller.appActions(f.app).isEmpty())
                    val before = folderWidgetSnapshot(f)
                    val widget = openFolderWidgetPicker(f, scenario, ui)
                    val bounds = android.graphics.Rect().also(widget::getBoundsInScreen)
                    val minimum = (48 * f.context.resources.displayMetrics.density).toInt()
                    assertTrue(bounds.width() >= minimum && bounds.height() >= minimum)
                    val picker = requireNotNull(ui.widgetPicker())
                    scenario.onActivity { activity ->
                        fun scroll(view: android.view.View): android.widget.ScrollView? {
                            if (view is android.widget.ScrollView) return view
                            if (view is android.view.ViewGroup) {
                                for (index in 0 until view.childCount) scroll(view.getChildAt(index))?.let { return it }
                            }
                            return null
                        }
                        val entries = requireNotNull(scroll(requireNotNull(picker.window).decorView)).getChildAt(0) as android.view.ViewGroup
                        val descriptions = (0 until entries.childCount).map { entries.getChildAt(it).contentDescription.toString() }
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        val expected = content.widgets.map { entry ->
                            val spans = workspace.defaultWidgetSpans(entry.info)
                            "${entry.widgetLabel}, ${spans.first} × ${spans.second}"
                        }
                        assertEquals("Folder pickers contain only this app's widgets", expected, descriptions)
                    }
                    assertEquals(before, folderWidgetSnapshot(f))
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    await("Back closes the widget picker and its folder and returns focus to Home") {
                        ui.widgetPicker() == null && ui.folderInstance() == null && ui.closed()
                    }
                    widget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    instrumentation.waitForIdleSync()
                    assertEquals(before, folderWidgetSnapshot(f))

                    reopenWidgetFolder(ui, dockFolder, folderId, slot, shortcutPin)
                    ui.showFolderMemberMenu(shortcutPin)
                    ui.clickFocused(f.context.getString(R.string.home_edit_widgets))
                    val shortcutLabel = "Configured fixture, ${f.context.getString(R.string.widget_picker_shortcut)}"
                    var shortcutRow: AccessibilityNodeInfo? = null
                    await("A shortcut-only app has a configuration row in the focused picker") {
                        val shortcutPicker = ui.widgetPicker() ?: return@await false
                        var focused = false
                        scenario.onActivity { focused = shortcutPicker.window?.decorView?.hasWindowFocus() == true }
                        if (!focused) return@await false
                        shortcutRow = ui.action(shortcutLabel)
                        shortcutRow?.window?.isFocused == true
                    }
                    val shortcut = requireNotNull(shortcutRow)
                    val target = android.graphics.Rect().also(shortcut::getBoundsInScreen)
                    assertTrue(target.width() >= minimum && target.height() >= minimum)
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    await("Back closes the shortcut picker and its folder and returns focus to Home") {
                        ui.widgetPicker() == null && ui.folderInstance() == null && ui.closed()
                    }
                    assertEquals(before, folderWidgetSnapshot(f))

                    reopenWidgetFolder(ui, dockFolder, folderId, slot, f.firstId)
                    openFolderWidgetPicker(f, scenario, ui)
                    val reopenedPicker = requireNotNull(ui.widgetPicker())
                    val location = IntArray(2)
                    await("The reopened picker has focus before the outside tap") {
                        var ready = false
                        scenario.onActivity { activity ->
                            val decor = requireNotNull(reopenedPicker.window).decorView
                            decor.getLocationOnScreen(location)
                            ready = decor.isLaidOut && decor.hasWindowFocus()
                        }
                        ready
                    }
                    val x = f.context.resources.displayMetrics.widthPixels / 2f
                    val y = location[1] / 2f
                    assertTrue("Fixture sheet must leave room for a tap above it", y > minimum)
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(
                        instrumentation.uiAutomation.executeShellCommand("input tap ${x.toInt()} ${y.toInt()}")
                    ).use { it.readBytes() }
                    await("Tapping outside closes the picker and its folder") { ui.widgetPicker() == null && ui.folderInstance() == null }
                    assertEquals(before, folderWidgetSnapshot(f))
                }
            }
        }
    }

    @Test
    fun folderShortcutConfigurationPlacesOneItemOnThePageAndPreservesItsSource() = runBlocking {
        for (dockFolder in listOf(false, true)) {
            withFolderWidgetFixture(dockFolder) { f, _, ui, folderId, _, shortcutPin ->
                val before = folderWidgetSnapshot(f)
                val source = requireNotNull(f.row(shortcutPin))
                assertEquals(folderId, source.folderId)
                ui.showFolderMemberMenu(shortcutPin)
                ui.click(f.context.getString(R.string.home_edit_widgets))
                val label = "Configured fixture, ${f.context.getString(R.string.widget_picker_shortcut)}"
                await("The configuration action appears") { ui.action(label) != null }
                ui.click(label)
                try {
                    awaitState(f.controller, "configured shortcut on the source page") { state ->
                        state.activePageId == f.pageId && state.workspaceCells.values.any {
                            it is CellContent.App && it.app.key.packageName == source.packageName &&
                                it.app.key.legacyId != null && it.app.label == "Configured fixture"
                        }
                    }
                    val after = folderWidgetSnapshot(f)
                    val added = (after.third - before.third.toSet()).single()
                    assertEquals(f.pageId, added.pageId)
                    assertEquals(source.className, added.className)
                    assertEquals(source.userSerial, added.userSerial)
                    assertNull(added.folderId)
                    assertNotNull(added.legacyId)
                    assertEquals(before, after.copy(third = after.third - added))
                    assertNull(ui.folderInstance())
                } finally {
                    f.ids += f.db.workspaceItemDao().getAll().filter {
                        it.pageId == f.pageId && it.packageName == source.packageName && it.legacyId != null
                    }.map { it.id }
                }
            }
        }
    }

    @Test
    fun folderWidgetPickerRejectsClosedReopenedRemovedAndReplacedSources() = runBlocking {
        for (dockFolder in listOf(false, true)) {
            withFolderWidgetFixture(dockFolder) { f, scenario, ui, folderId, slot, _ ->
                val originalRow = requireNotNull(f.row(f.firstId))
                val before = folderWidgetSnapshot(f)
                val originalFolder = requireNotNull(ui.folderInstance())
                val staleClosed = openFolderWidgetPicker(f, scenario, ui)
                ui.dismissFolder()
                await("Closing the folder closes its picker") { ui.widgetPicker() == null && ui.folderInstance() == null }
                reopenWidgetFolder(ui, dockFolder, folderId, slot, f.firstId)
                assertTrue(ui.folderInstance() !== originalFolder)
                staleClosed.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                assertEquals(before, folderWidgetSnapshot(f))

                val staleRemoved = openFolderWidgetPicker(f, scenario, ui)
                f.db.workspaceItemDao().deleteById(f.firstId)
                awaitState(f.controller, "removed widget source") {
                    it.folderContents[folderId].orEmpty().none { pin -> pin.id == f.firstId }
                }
                await("Removing the member closes its picker") { ui.widgetPicker() == null }
                val afterRemoval = folderWidgetSnapshot(f)
                staleRemoved.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                assertEquals(afterRemoval, folderWidgetSnapshot(f))
                f.db.workspaceItemDao().insert(originalRow)
                awaitState(f.controller, "restored widget source") {
                    it.folderContents[folderId].orEmpty().any { pin -> pin.id == f.firstId && pin.app.key == f.app.key }
                }

                val staleReplaced = openFolderWidgetPicker(f, scenario, ui)
                val replacement = AppKey(
                    InstrumentationRegistry.getInstrumentation().context.packageName,
                    DrawerEditFixtureActivity::class.java.name,
                    f.app.key.userSerial,
                )
                f.db.withTransaction {
                    f.db.workspaceItemDao().deleteById(f.firstId)
                    f.db.workspaceItemDao().insert(originalRow.copy(packageName = replacement.packageName, className = replacement.className))
                }
                awaitState(f.controller, "replaced widget source") {
                    it.folderContents[folderId].orEmpty().any { pin -> pin.id == f.firstId && pin.app.key == replacement }
                }
                await("Replacing the member closes its picker") { ui.widgetPicker() == null }
                val afterReplacement = folderWidgetSnapshot(f)
                staleReplaced.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                assertEquals(afterReplacement, folderWidgetSnapshot(f))
                f.db.withTransaction {
                    f.db.workspaceItemDao().deleteById(f.firstId)
                    f.db.workspaceItemDao().insert(originalRow)
                }
            }
        }
    }

    @Test
    fun folderWidgetPickerInvalidatesOnPagePositionLockAndProfileChanges() = runBlocking {
        for (dockFolder in listOf(false, true)) {
            withFolderWidgetFixture(dockFolder) { f, scenario, ui, folderId, slot, _ ->
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                val originalFolderRow = requireNotNull(f.db.folderDao().getById(folderId))

                val stalePage = openFolderWidgetPicker(f, scenario, ui)
                val otherPage = f.controller.state.value.pageIds.first { it != f.pageId }
                f.controller.selectWorkspacePage(otherPage)
                awaitState(f.controller, "switching workspace pages") { it.activePageId == otherPage && !it.isDragPagePreview }
                await("Changing workspace pages closes the picker") { ui.widgetPicker() == null }
                val afterPage = folderWidgetSnapshot(f)
                stalePage.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                instrumentation.waitForIdleSync()
                assertEquals(afterPage, folderWidgetSnapshot(f))
                f.controller.selectWorkspacePage(f.pageId)
                awaitState(f.controller, "returning to the folder page") { it.activePageId == f.pageId && !it.isDragPagePreview }
                if (ui.folderInstance() == null) reopenWidgetFolder(ui, dockFolder, folderId, slot, f.firstId)
                else ui.awaitFolderMember(f.firstId)

                if (dockFolder) {
                    val staleDockPage = openFolderWidgetPicker(f, scenario, ui)
                    scenario.onActivity { activity ->
                        val dock = activity.findViewById<DockView>(R.id.dock)
                        dock.showPage((dock.currentPage + 1) % dock.pageCount)
                    }
                    await("Changing dock pages closes the folder picker") { ui.widgetPicker() == null }
                    val afterDockPage = folderWidgetSnapshot(f)
                    staleDockPage.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    instrumentation.waitForIdleSync()
                    assertEquals(afterDockPage, folderWidgetSnapshot(f))
                    scenario.onActivity { it.findViewById<DockView>(R.id.dock).showPage(DockPages.pageOf(slot)) }
                    ui.awaitFolderMember(f.firstId)
                }

                val stalePosition = openFolderWidgetPicker(f, scenario, ui)
                val movedSlot = if (dockFolder) {
                    val state = f.controller.state.value
                    (0 until state.dockPageCount).asSequence().flatMap { page ->
                        (0 until state.dockCapacity).asSequence().map { column ->
                            DockPages.globalSlot(page, column, state.dockCapacity)
                        }
                    }.first { it !in state.dock.slots }
                } else 1
                f.db.folderDao().update(originalFolderRow.copy(cellIndex = movedSlot))
                awaitState(f.controller, "moving the source folder") { it.folders[folderId]?.cellIndex == movedSlot }
                await("Moving the folder closes its picker") { ui.widgetPicker() == null }
                val afterMove = folderWidgetSnapshot(f)
                stalePosition.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                instrumentation.waitForIdleSync()
                assertEquals(afterMove, folderWidgetSnapshot(f))
                f.db.folderDao().update(originalFolderRow)
                awaitState(f.controller, "restoring the folder position") { it.folders[folderId]?.cellIndex == slot }
                if (ui.folderInstance() == null) reopenWidgetFolder(ui, dockFolder, folderId, slot, f.firstId)
                else ui.awaitFolderMember(f.firstId)

                val staleLocked = openFolderWidgetPicker(f, scenario, ui)
                assertTrue(f.prefs.edit().putBoolean("workspace_layout_locked", true).commit())
                await("Locking closes the folder picker") { ui.widgetPicker() == null }
                val afterLock = folderWidgetSnapshot(f)
                staleLocked.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                instrumentation.waitForIdleSync()
                assertEquals(afterLock, folderWidgetSnapshot(f))
                ui.showFolderMemberMenu(f.firstId)
                assertNull("A locked folder has no Widgets action", ui.action(f.context.getString(R.string.home_edit_widgets)))
                instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                await("The locked member menu closes") { ui.action(f.context.getString(R.string.menu_app_info)) == null }
                assertTrue(f.prefs.edit().putBoolean("workspace_layout_locked", false).commit())
                await("The workspace unlocks") {
                    var locked = true
                    scenario.onActivity { locked = it.findViewById<WorkspaceView>(R.id.workspace).isLayoutLocked() }
                    !locked
                }

                val staleProfile = openFolderWidgetPicker(f, scenario, ui)
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = {
                        dev.vladon.vesna.launcher.data.DrawerProfileAccess(
                            emptySet(), false, reportedSerials = setOf(f.app.key.userSerial),
                            personalSerial = f.app.key.userSerial,
                        )
                    }
                }
                await("An unavailable profile closes its picker") { ui.widgetPicker() == null }
                val afterProfile = folderWidgetSnapshot(f)
                staleProfile.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                instrumentation.waitForIdleSync()
                assertEquals(afterProfile, folderWidgetSnapshot(f))
                scenario.onActivity { activity ->
                    activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = { required ->
                        drawerProfileAccess(f.context, required)
                    }
                }
                await("The profile becomes available again") {
                    var available = false
                    scenario.onActivity { available = it.findViewById<DrawerView>(R.id.drawer).isProfileCurrent(f.app.key.userSerial) }
                    available
                }
            }
        }
    }

    @Test
    fun folderWidgetSelectionRechecksMemberAfterTheProviderQuery() = runBlocking {
        for (dockFolder in listOf(false, true)) {
            withFolderWidgetFixture(dockFolder) { f, scenario, ui, folderId, _, _ ->
                val armed = AtomicBoolean(false)
                val entered = CountDownLatch(1)
                val release = CountDownLatch(1)
                val clickDone = CountDownLatch(1)
                val original = requireNotNull(f.row(f.firstId))
                var actionSucceeded = false
                try {
                    scenario.onActivity { activity ->
                        activity.findViewById<DrawerView>(R.id.drawer).profileAccessProvider = { required ->
                            if (armed.get() && Thread.currentThread().stackTrace.any { it.methodName == "pickerSourceCurrent" } &&
                                armed.compareAndSet(true, false)
                            ) {
                                entered.countDown()
                                check(release.await(20, TimeUnit.SECONDS))
                            }
                            drawerProfileAccess(f.context, required)
                        }
                    }
                    await("The profile refresh restores the folder") {
                        var current = false
                        scenario.onActivity { current = it.findViewById<DrawerView>(R.id.drawer).isProfileCurrent(f.app.key.userSerial) }
                        current && ui.folderInstance() != null
                    }
                    ui.awaitFolderMember(f.firstId)
                    val widget = openFolderWidgetPicker(f, scenario, ui)
                    armed.set(true)
                    val clickThread = Thread {
                        try {
                            actionSucceeded = widget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        } finally {
                            clickDone.countDown()
                        }
                    }.apply { isDaemon = true; start() }
                    try {
                        assertTrue("Selection reached its post-query source check", entered.await(10, TimeUnit.SECONDS))
                        f.db.workspaceItemDao().deleteById(f.firstId)
                        awaitState(f.controller, "member removed while selection is in flight") {
                            it.folderContents[folderId].orEmpty().none { pin -> pin.id == f.firstId }
                        }
                        val afterRemoval = folderWidgetSnapshot(f)
                        release.countDown()
                        assertTrue("The selection action completed", clickDone.await(10, TimeUnit.SECONDS))
                        assertTrue(actionSucceeded)
                        await("The stale selection cannot leave a picker open") { ui.widgetPicker() == null }
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
                        assertEquals(afterRemoval, folderWidgetSnapshot(f))
                    } finally {
                        release.countDown()
                        clickThread.join(10_000)
                    }
                } finally {
                    release.countDown()
                    if (f.row(f.firstId) == null) f.db.workspaceItemDao().insert(original)
                }
            }
        }
    }

    @Test
    fun folderShortcutItemsNeverOfferWidgets() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val launcher = context.getSystemService(android.content.pm.LauncherApps::class.java)
        assumeTrue("Published shortcut fixtures require the launcher role", launcher.hasShortcutHostPermission())
        val shortcuts = context.getSystemService(android.content.pm.ShortcutManager::class.java)
        val publisher = android.content.ComponentName(context, HomeActivity::class.java)
        val used = (shortcuts.dynamicShortcuts + shortcuts.manifestShortcuts).count { it.activity == publisher }
        assumeTrue("The fixture needs an unused shortcut slot", used < shortcuts.maxShortcutCountPerActivity)
        val shortcutId = "folder_widget_${SystemClock.uptimeMillis()}"
        val label = "Folder widget shortcut $shortcutId"
        val shortcut = android.content.pm.ShortcutInfo.Builder(context, shortcutId)
            .setActivity(publisher)
            .setShortLabel(label)
            .setIntent(Intent(context, dev.vladon.vesna.launcher.settings.SettingsActivity::class.java).setAction(Intent.ACTION_VIEW))
            .build()
        assertTrue(shortcuts.addDynamicShortcuts(listOf(shortcut)))
        try {
            for (dockFolder in listOf(false, true)) {
                withFolderWidgetFixture(dockFolder) { f, _, ui, folderId, _, _ ->
                    val pinId = f.db.workspaceItemDao().insert(WorkspaceItemEntity(
                        packageName = f.app.key.packageName,
                        className = f.app.key.className,
                        userSerial = f.app.key.userSerial,
                        container = Container.WORKSPACE.name,
                        cellIndex = 3,
                        folderId = folderId,
                        shortcutId = shortcutId,
                        shortcutLabel = label,
                    ))
                    f.ids += pinId
                    awaitState(f.controller, "published shortcut in folder") {
                        it.folderContents[folderId].orEmpty().any { pin -> pin.id == pinId && pin.app.key.shortcutId == shortcutId }
                    }
                    ui.showFolderMemberMenu(pinId)
                    assertNull("A shortcut from a widget provider is not an app widget source", ui.action(context.getString(R.string.home_edit_widgets)))
                    instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                }
            }
        } finally {
            shortcuts.removeDynamicShortcuts(listOf(shortcutId))
        }
    }

    @Test
    fun selectingFolderWidgetStartsTheExistingBindOrPlacementFlow() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(
            "Binding the fixture needs explicit user consent",
            InstrumentationRegistry.getArguments().getString("widgetFixtureBindingConsent") == "confirmed",
        )
        for (dockFolder in listOf(false, true)) {
            withFolderWidgetFixture(dockFolder) { f, scenario, ui, _, _, _ ->
                val graph = VesnaApplication.graph(f.context)
                val host = graph.widgetHostManager
                val manager = android.appwidget.AppWidgetManager.getInstance(f.context)
                val provider = android.content.ComponentName(f.context, WidgetFixtureProvider::class.java)
                val beforeIds = host.host().appWidgetIds.toSet()
                val beforeItems = f.db.workspaceItemDao().getAll().sortedBy { it.id }
                var selectedId: Int? = null
                try {
                    val widget = openFolderWidgetPicker(f, scenario, ui)
                    assertEquals(beforeIds, host.host().appWidgetIds.toSet())
                    assertTrue(widget.performAction(AccessibilityNodeInfo.ACTION_CLICK))
                    await("Selecting the widget allocates an ID for the existing bind or placement flow") {
                        val pending = host.pending()
                        val committed = runBlocking {
                            graph.widgetDao.forPage(f.pageId).firstOrNull {
                                it.providerPackage == provider.packageName && it.providerClass == provider.className &&
                                    it.userSerial == f.app.key.userSerial && it.appWidgetId !in beforeIds
                            }?.appWidgetId
                        }
                        val id = pending?.takeIf {
                            it.provider == provider && it.userSerial == f.app.key.userSerial && it.pageId == f.pageId
                        }?.appWidgetId ?: committed
                        if (id != null && id !in beforeIds && id in host.host().appWidgetIds) selectedId = id
                        selectedId != null
                    }
                    val id = requireNotNull(selectedId)
                    var bound = false
                    await("Binding either succeeds or requests platform permission") {
                        bound = manager.getAppWidgetInfo(id) != null
                        bound || scenario.state != androidx.lifecycle.Lifecycle.State.RESUMED
                    }
                    if (bound) {
                        val placed = withTimeoutOrNull(10_000) {
                            graph.widgetDao.observeAll().first { rows -> rows.any { it.appWidgetId == id } }
                                .first { it.appWidgetId == id }
                        } ?: throw AssertionError("The selected widget was not placed")
                        assertEquals(f.pageId, placed.pageId)
                        assertEquals(provider.packageName, placed.providerPackage)
                        assertEquals(provider.className, placed.providerClass)
                        assertEquals(f.app.key.userSerial, placed.userSerial)
                        assertEquals(provider, manager.getAppWidgetInfo(id).provider)
                    } else {
                        instrumentation.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                        await("Cancelling system binding releases the widget ID") { id !in host.host().appWidgetIds.toSet() }
                        assertTrue(graph.widgetDao.forPage(f.pageId).none { it.appWidgetId == id })
                    }
                    await("A confirmed widget selection closes its source folder") { ui.folderInstance() == null }
                    assertEquals(beforeItems, f.db.workspaceItemDao().getAll().sortedBy { it.id })
                } finally {
                    selectedId?.let { id ->
                        host.pending()?.takeIf { it.appWidgetId == id }?.let { host.cancel(it.token) }
                        graph.widgetDao.forPage(f.pageId).filter { it.appWidgetId == id }.forEach {
                            graph.widgetDao.deleteById(it.id)
                            host.release(it)
                        }
                    }
                }
            }
        }
    }

    private suspend fun folderWidgetSnapshot(f: Fixture): Triple<Set<Int>, List<WidgetEntity>, List<WorkspaceItemEntity>> {
        val graph = VesnaApplication.graph(f.context)
        return Triple(
            WidgetHostManager(f.context, graph.widgetDao).host().appWidgetIds.toSet(),
            graph.widgetDao.all().sortedBy { it.id },
            f.db.workspaceItemDao().getAll().sortedBy { it.id },
        )
    }

    private fun openFolderWidgetPicker(
        f: Fixture,
        scenario: ActivityScenario<HomeActivity>,
        ui: PinEditor,
    ): AccessibilityNodeInfo {
        val provider = android.content.ComponentName(f.context, WidgetFixtureProvider::class.java)
        val entry = requireNotNull(loadAppWidgetPicker(f.context, f.app.key)).widgets.first { it.info.provider == provider }
        var spans = 0 to 0
        scenario.onActivity { spans = it.findViewById<WorkspaceView>(R.id.workspace).defaultWidgetSpans(entry.info) }
        val label = "${entry.widgetLabel}, ${spans.first} × ${spans.second}"
        ui.showFolderMemberMenu(f.firstId)
        ui.click(f.context.getString(R.string.home_edit_widgets))
        await("The folder's scoped widget picker opens") { ui.action(label) != null }
        return requireNotNull(ui.action(label))
    }

    private fun reopenWidgetFolder(ui: PinEditor, dockFolder: Boolean, folderId: Long, slot: Int, pinId: Long) {
        if (dockFolder) ui.openDockFolder(folderId, slot) else ui.openWorkspaceFolder(0, folderId)
        ui.awaitFolderMember(pinId)
    }

    private suspend fun withFolderWidgetFixture(
        dockFolder: Boolean,
        theme: ThemeMode = ThemeMode.LIGHT,
        block: suspend (Fixture, ActivityScenario<HomeActivity>, PinEditor, Long, Int, Long) -> Unit,
    ) {
        withFixture(useOwnApp = true) { f ->
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val graph = VesnaApplication.graph(f.context)
            val repository = graph.workspaceRepository
            val initial = f.controller.state.value
            val folderPreferences = FolderPreferences(f.context)
            val savedMode = folderPreferences.mode
            val appearance = AppearancePreferences(f.context)
            val savedTheme = appearance.themeMode
            val popupKeys = listOf(PopupMenuPreferences.UNINSTALL_HOME, PopupMenuPreferences.STORE_HOME, "badge_popup_content")
            val savedPopup = f.prefs.all.filterKeys { it in popupKeys }
            var folderId: Long? = null
            var negativeId: Long? = null
            try {
                folderPreferences.mode = if (dockFolder) FolderMode.IMMERSIVE else FolderMode.WINDOW
                appearance.themeMode = theme
                f.prefs.edit().putBoolean(PopupMenuPreferences.UNINSTALL_HOME, false)
                    .putBoolean(PopupMenuPreferences.STORE_HOME, false).putBoolean("badge_popup_content", false).commit()
                if (dockFolder) {
                    repository.setDockGeometry(DockPages.MAX_CAPACITY, DockPages.MAX_PAGES)
                    awaitState(f.controller, "expanded dock for folder widget fixture") {
                        it.dockCapacity == DockPages.MAX_CAPACITY && it.dockPageCount == DockPages.MAX_PAGES
                    }
                }
                val current = f.controller.state.value
                val slot = if (dockFolder) {
                    (0 until current.dockPageCount).asSequence().flatMap { page ->
                        (0 until current.dockCapacity).asSequence().map { column ->
                            DockPages.globalSlot(page, column, current.dockCapacity)
                        }
                    }.firstOrNull { it !in current.dock.slots }
                        ?: throw AssertionError("A free dock slot is required")
                } else 0
                val noProvider = AppKey(instrumentation.context.packageName, DrawerEditFixtureActivity::class.java.name, f.app.key.userSerial)
                assertTrue(android.appwidget.AppWidgetManager.getInstance(f.context)
                    .getInstalledProvidersForPackage(noProvider.packageName, Process.myUserHandle()).orEmpty().isEmpty())
                f.db.withTransaction {
                    val id = f.db.folderDao().insert(FolderEntity(
                        title = "Widget folder fixture",
                        cellIndex = slot,
                        pageId = if (dockFolder) null else f.pageId,
                        container = if (dockFolder) Container.DOCK.name else Container.WORKSPACE.name,
                    ))
                    folderId = id
                    f.db.workspaceItemDao().updateFolder(f.firstId, id)
                    f.db.workspaceItemDao().updateFolder(f.secondId, id)
                    negativeId = f.db.workspaceItemDao().insert(WorkspaceItemEntity(
                        packageName = noProvider.packageName,
                        className = noProvider.className,
                        userSerial = noProvider.userSerial,
                        container = Container.WORKSPACE.name,
                        cellIndex = 2,
                        folderId = id,
                    )).also { f.ids += it }
                }
                val id = requireNotNull(folderId)
                val noWidgetPin = requireNotNull(negativeId)
                awaitState(f.controller, "folder widget fixture members") {
                    it.folderContents[id].orEmpty().map { pin -> pin.id }.containsAll(listOf(f.firstId, f.secondId, noWidgetPin))
                }
                ActivityScenario.launch(HomeActivity::class.java).use { scenario ->
                    f.selectPage()
                    val ui = PinEditor(scenario)
                    if (dockFolder) ui.openDockFolder(id, slot) else ui.openWorkspaceFolder(0, id)
                    ui.awaitFolderMember(f.firstId)
                    block(f, scenario, ui, id, slot, noWidgetPin)
                }
            } finally {
                f.db.withTransaction {
                    f.db.workspaceItemDao().updatePlacement(f.firstId, Container.WORKSPACE.name, 0, f.pageId)
                    f.db.workspaceItemDao().updatePlacement(f.secondId, Container.WORKSPACE.name, 1, f.pageId)
                    f.ids.filter { it != f.firstId && it != f.secondId }.forEach { f.db.workspaceItemDao().deleteById(it) }
                    folderId?.let { f.db.folderDao().deleteById(it) }
                }
                folderPreferences.mode = savedMode
                appearance.themeMode = savedTheme
                f.prefs.edit().apply {
                    popupKeys.forEach(::remove)
                    savedPopup.forEach { (key, value) -> if (value is Boolean) putBoolean(key, value) }
                }.commit()
                if (dockFolder) repository.setDockGeometry(initial.dockCapacity, initial.dockPageCount)
            }
        }
    }

    private data class Fixture(
        val context: Context,
        val db: LauncherDatabase,
        val controller: LauncherController,
        val app: LauncherApp,
        val pageId: Long,
        val firstId: Long,
        val secondId: Long,
        val ids: MutableList<Long>,
    ) {
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)

        suspend fun row(id: Long) = db.workspaceItemDao().getAll().firstOrNull { it.id == id }

        fun assertProtectedSwipe(token: String?, className: String?, userSerial: Long?, target: AppKey) {
            val value = requireNotNull(token)
            assertTrue(value.startsWith(GestureTargetStore.TOKEN_PREFIX))
            assertFalse(value.contains(target.packageName))
            assertFalse(value.contains(target.className))
            assertNull(className)
            assertNull(userSerial)
        }

        suspend fun selectPage() {
            awaitState(controller, "Home selecting its main page") { it.mainPageId != null && it.activePageId == it.mainPageId }
            controller.selectWorkspacePage(pageId)
            awaitState(controller, "fixture page") { it.activePageId == pageId }
        }

        suspend fun awaitPin(cell: Int, id: Long, label: String) {
            awaitState(controller, "pin $id with label $label") { state ->
                val pin = state.workspaceCells[cell] as? CellContent.App
                state.activePageId == pageId && pin != null && pin.pinId == id && pin.app.label == label
            }
        }

        suspend fun pinReadBarrier() {
            assertEquals(firstId, controller.workspacePinId(app, 0, pageId))
        }
    }

    private suspend fun withFixture(useOwnApp: Boolean = false, usePlainApp: Boolean = false, block: suspend (Fixture) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        val graph = VesnaApplication.graph(context)
        val db = graph.database
        val controller = graph.controller
        val prefs = context.getSharedPreferences("vesna_launcher", Context.MODE_PRIVATE)
        val feedPrefs = context.getSharedPreferences("feed_cards", Context.MODE_PRIVATE)
        val keys = listOf("workspace_layout_locked", "gesture_hint_shown", "drawer_hidden_apps", "dock_visible")
        val original = prefs.all.filterKeys { it in keys }
        val originalUsage = feedPrefs.all.filterKeys { it == "usage" || it == "usage_sequence" }
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        var originalPage: Long? = null
        var pageId: Long? = null
        val ids = mutableListOf<Long>()
        var failure: Throwable? = null
        try {
            val serial = requireNotNull(context.getSystemService(UserManager::class.java))
                .getSerialNumberForUser(Process.myUserHandle())
            assumeTrue("The launcher intent monitor requires the primary profile", serial == 0L)
            val seeded = withTimeoutOrNull(15_000) {
                while (!graph.workspaceRepository.isSeeded()) delay(50)
                true
            } ?: false
            assertTrue("Workspace seeding completed", seeded)
            val initial = awaitState(controller, "ready catalogue and workspace") {
                it.catalogueReady && it.pageIds.isNotEmpty() && it.apps.any { app ->
                    app.key.userSerial == serial && app.key.shortcutId == null && app.key.legacyId == null && app.label.isNotBlank()
                }
            }
            originalPage = initial.activePageId
            val app = when {
                useOwnApp -> LauncherApp(AppKey(context.packageName, HomeActivity::class.java.name, serial), context.getString(R.string.app_name))
                usePlainApp -> initial.apps.first { candidate ->
                    candidate.key.userSerial == serial &&
                        candidate.key.shortcutId == null &&
                        candidate.key.legacyId == null &&
                        candidate.label.isNotBlank() &&
                        candidate.key.packageName != context.packageName &&
                        loadAppWidgetPicker(context, candidate.key)?.isEmpty == true &&
                        controller.appActions(candidate).isEmpty()
                }
                else -> initial.apps.first { it.key.userSerial == serial && it.key.shortcutId == null && it.key.legacyId == null && it.label.isNotBlank() }
            }
            assertTrue(prefs.edit().putBoolean("workspace_layout_locked", false).putBoolean("gesture_hint_shown", true)
                .putBoolean("dock_visible", true).commit())
            val drawerPrefs = DrawerPreferences(context)
            drawerPrefs.hiddenApps = drawerPrefs.hiddenApps - app.key
            serviceInfo.flags = originalFlags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
            automation.serviceInfo = serviceInfo
            db.withTransaction {
                val pages = db.workspacePageDao()
                val page = pages.insert(WorkspacePageEntity(rank = pages.getAll().last().rank + 1))
                pageId = page
                repeat(2) { cell ->
                    ids.add(db.workspaceItemDao().insert(WorkspaceItemEntity(
                        packageName = app.key.packageName,
                        className = app.key.className,
                        userSerial = serial,
                        container = Container.WORKSPACE.name,
                        cellIndex = cell,
                        pageId = page,
                    )))
                }
            }
            val f = Fixture(context, db, controller, app, requireNotNull(pageId), ids[0], ids[1], ids)
            awaitState(controller, "fixture pins") { f.pageId in it.pageIds }
            block(f)
        } catch (error: Throwable) {
            failure = error
            throw error
        } finally {
            try {
                originalPage?.let { page ->
                    controller.selectWorkspacePage(page)
                    awaitState(controller, "restoring the original page") { it.activePageId == page }
                }
                db.withTransaction {
                    ids.forEach { db.workspaceItemDao().deleteById(it) }
                    pageId?.let { db.workspacePageDao().deleteIfEmpty(it) }
                }
                pageId?.let { page -> awaitState(controller, "removing the fixture page") { page !in it.pageIds } }
                val restore = prefs.edit()
                for (key in keys) when (val value = original[key]) {
                    null -> restore.remove(key)
                    is Boolean -> restore.putBoolean(key, value)
                    is Set<*> -> restore.putStringSet(key, value.filterIsInstance<String>().toSet())
                }
                assertTrue(restore.commit())
                val feedRestore = feedPrefs.edit()
                for (key in listOf("usage", "usage_sequence")) when (val value = originalUsage[key]) {
                    null -> feedRestore.remove(key)
                    is String -> feedRestore.putString(key, value)
                    is Long -> feedRestore.putLong(key, value)
                }
                assertTrue(feedRestore.commit())
                serviceInfo.flags = originalFlags
                automation.serviceInfo = serviceInfo
            } catch (cleanup: Throwable) {
                failure?.addSuppressed(cleanup) ?: throw cleanup
            }
        }
    }

    private class PinEditor(private val scenario: ActivityScenario<HomeActivity>) {
        private val instrumentation = InstrumentationRegistry.getInstrumentation()
        private val automation = instrumentation.uiAutomation
        private val context = instrumentation.targetContext
        private val dialogTitle = context.getString(R.string.folder_shortcut_edit_title)
        private var lastBackState = "none"

        private fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.windows.asSequence()
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .mapNotNull { it.root }
                .filter { it.packageName?.toString() == context.packageName }
                .mapNotNull { it.findVisible(predicate) }
                .firstOrNull()
        }

        private fun pickerRoot(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val heading = context.getString(R.string.icon_swipe_choose_action)
            val apps = context.getString(R.string.drawer_tab_apps)
            val close = context.getString(R.string.icon_swipe_close)
            val candidates = automation.windows.mapNotNull { window ->
                if (window.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@mapNotNull null
                val root = window.root ?: return@mapNotNull null
                if (root.packageName?.toString() != context.packageName ||
                    root.findVisible { it.text?.toString() == heading } == null ||
                    root.findVisible {
                        it.text?.toString()?.equals(apps, ignoreCase = true) == true ||
                            it.contentDescription?.toString()?.equals(apps, ignoreCase = true) == true
                    } == null ||
                    root.findVisible { it.contentDescription?.toString() == close } == null
                ) return@mapNotNull null
                window to root
            }
            return (candidates.firstOrNull { it.first.isFocused }
                ?: candidates.firstOrNull { it.first.isActive }
                ?: candidates.firstOrNull())?.second
        }

        private fun findInPicker(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
            pickerRoot()?.findVisible(predicate)

        private fun windowDiagnostics(): String {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            val heading = context.getString(R.string.icon_swipe_choose_action)
            val apps = context.getString(R.string.drawer_tab_apps)
            return automation.windows.take(12).joinToString(prefix = "[", postfix = "]") { window ->
                val root = window.root
                val hasHeading = root?.findVisible { it.text?.toString() == heading } != null
                val hasApps = root?.findVisible {
                    it.text?.toString()?.equals(apps, ignoreCase = true) == true ||
                        it.contentDescription?.toString()?.equals(apps, ignoreCase = true) == true
                } != null
                val hasEditable = root?.findVisible { it.isEditable } != null
                val info = context.getString(R.string.menu_app_info)
                val edit = context.getString(R.string.icon_swipe_edit)
                val hasInfo = root?.findVisible { it.text?.toString() == info || it.contentDescription?.toString() == info } != null
                val hasEdit = root?.findVisible { it.text?.toString() == edit || it.contentDescription?.toString() == edit } != null
                val hasFolderList = root?.findVisible { it.viewIdResourceName?.endsWith(":id/folder_list") == true } != null
                "id=${window.id}, type=${window.type}, title=${window.title}, focused=${window.isFocused}, " +
                    "active=${window.isActive}, package=${root?.packageName}, heading=$hasHeading, " +
                    "apps=$hasApps, editable=$hasEditable, appInfo=$hasInfo, edit=$hasEdit, folderList=$hasFolderList"
            }
        }

        private fun dialogWindow(): AccessibilityWindowInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.windows.firstOrNull {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.title?.toString() == dialogTitle
            }
        }

        private fun windowEditor(window: AccessibilityWindowInfo): AccessibilityNodeInfo? {
            val root = window.root ?: return null
            if (root.packageName?.toString() != context.packageName) return null
            return root.findVisible { it.isEditable }
        }

        private fun editorHasWindowFocus(): Boolean {
            val window = dialogWindow() ?: return false
            return window.isFocused && windowEditor(window) != null
        }

        fun editor() = dialogWindow()?.let { windowEditor(it) }

        fun closed(): Boolean {
            if (dialogWindow() != null) return false
            var focused = false
            scenario.onActivity { focused = it.window.decorView.hasWindowFocus() }
            return focused
        }

        fun awaitClosed(message: String, cell: Int? = null) {
            try {
                await(message) { closed() }
            } catch (error: AssertionError) {
                val currentEditor = editor()
                val dialogFocused = dialogWindow()?.isFocused
                var homeFocused = false
                scenario.onActivity { homeFocused = it.window.decorView.hasWindowFocus() }
                val imeVisible = keyboardVisible()
                val windows = automation.windows.joinToString { window ->
                    "{type=${window.type}, title=${window.title}, focused=${window.isFocused}, active=${window.isActive}}"
                }
                throw AssertionError(
                    "$message; lastBackState=[$lastBackState]; " +
                        "editorSelection=${currentEditor?.textSelectionStart}..${currentEditor?.textSelectionEnd}, " +
                        "editorFocused=${currentEditor?.isFocused}, dialogFocused=$dialogFocused, " +
                        "homeFocused=$homeFocused, imeVisible=$imeVisible, windows=[$windows]" +
                        (cell?.let { "; ${workspaceDiagnostics(it)}" } ?: ""),
                    error,
                )
            }
        }

        fun keyboardVisible() = automation.windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

        fun awaitRecreatedEditorReady(keyboardShown: Boolean = false) {
            try {
                await("The recreated pin editor owns focus") {
                    val window = dialogWindow()
                    val pickerGone = pickerRoot() == null
                    window != null && window.isFocused && windowEditor(window) != null && pickerGone && keyboardVisible() == keyboardShown
                }
            } catch (error: AssertionError) {
                throw AssertionError("The recreated pin editor was not ready; windows=${windowDiagnostics()}", error)
            }
        }

        fun open(cell: Int) {
            await("The pin tile is ready") {
                var ready = false
                scenario.onActivity { activity ->
                    val tile = activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(cell)
                    ready = tile?.isAttachedToWindow == true && tile.isShown &&
                        !activity.findViewById<WorkspaceView>(R.id.workspace).isLayoutLocked()
                }
                ready
            }
            scenario.onActivity { activity ->
                assertTrue(requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(cell)).performLongClick())
            }
            click(context.getString(R.string.icon_swipe_edit))
            await("The pin editor opens with the keyboard hidden") { editorHasWindowFocus() && !keyboardVisible() }
        }

        private fun folderGrid(activity: HomeActivity): RecyclerView? {
            val dialogField = HomeActivity::class.java.getDeclaredField("folderDialog").apply { isAccessible = true }
            val dialog = dialogField.get(activity) ?: return null
            val listField = FolderDialog::class.java.getDeclaredField("list").apply { isAccessible = true }
            return listField.get(dialog) as? RecyclerView
        }

        private fun folderDiagnostics(): String {
            var snapshot = ""
            scenario.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val grid = folderGrid(activity)
                val ids = (grid?.adapter as? FolderContentsAdapter)?.currentList?.map { it.id }
                val popupField = HomeActivity::class.java.getDeclaredField("activePopup").apply { isAccessible = true }
                val popup = popupField.get(activity) as? VesnaPopupMenu
                snapshot = "pending=${drawer.profileAccessPending}, eligible=${drawer.eligibleProfileSerials}, " +
                    "gridAttached=${grid?.isAttachedToWindow}, gridShown=${grid?.isShown}, " +
                    "gridPendingUpdates=${grid?.hasPendingAdapterUpdates()}, gridAnimating=${grid?.itemAnimator?.isRunning}, " +
                    "ids=$ids, popup=$popup, popupShowing=${popup?.popupForTesting?.isShowing}"
            }
            return "$snapshot, windows=${windowDiagnostics()}"
        }

        fun openWorkspaceFolder(cell: Int, expectedFolderId: Long? = null) {
            try {
                await("The workspace folder is ready") {
                    var ready = false
                    scenario.onActivity { activity ->
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        val content = workspace.contentAt(cell) as? CellContent.FolderCell
                        val tile = workspace.findChildForCell(cell)
                        ready = content != null && (expectedFolderId == null || content.folder.id == expectedFolderId) &&
                            tile?.isAttachedToWindow == true && tile.isShown &&
                            !activity.findViewById<DrawerView>(R.id.drawer).profileAccessPending
                    }
                    ready
                }
            } catch (error: AssertionError) {
                throw AssertionError("The workspace folder was not ready; ${folderDiagnostics()}", error)
            }
            scenario.onActivity { activity -> assertTrue(requireNotNull(activity.findViewById<WorkspaceView>(R.id.workspace).findChildForCell(cell)).performClick()) }
        }

        fun openDockFolder(folderId: Long, slot: Int) {
            await("The dock folder is ready") {
                var ready = false
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    dock.showPage(DockPages.pageOf(slot))
                    val index = VesnaApplication.graph(context).controller.state.value.dock.entries
                        .indexOfFirst { it.identity == DockIdentity.Folder(folderId) }
                    val tile = if (index >= 0) dock.childAtPin(index) else null
                    ready = tile?.isAttachedToWindow == true && tile.isShown &&
                        !activity.findViewById<DrawerView>(R.id.drawer).profileAccessPending
                }
                ready
            }
            scenario.onActivity { activity ->
                val dock = activity.findViewById<DockView>(R.id.dock)
                val index = VesnaApplication.graph(context).controller.state.value.dock.entries
                    .indexOfFirst { it.identity == DockIdentity.Folder(folderId) }
                assertTrue(requireNotNull(dock.childAtPin(index)).performClick())
            }
        }

        fun showFolderMemberMenu(pinId: Long) {
            awaitFolderMember(pinId)
            scenario.onActivity { activity ->
                val view = requireNotNull(folderGrid(activity)?.findViewHolderForItemId(pinId)).itemView
                assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
            }
            await("The folder member menu opens") { action(context.getString(R.string.menu_app_info)) != null }
        }

        fun action(label: String): AccessibilityNodeInfo? = find {
            it.isClickable && (it.text?.toString() == label || it.contentDescription?.toString() == label)
        }

        fun folderInstance(): FolderDialog? {
            var dialog: FolderDialog? = null
            scenario.onActivity { activity ->
                val field = HomeActivity::class.java.getDeclaredField("folderDialog").apply { isAccessible = true }
                dialog = field.get(activity) as? FolderDialog
            }
            return dialog
        }

        fun widgetPicker(): AppWidgetPickerDialog? {
            var dialog: AppWidgetPickerDialog? = null
            scenario.onActivity { activity ->
                val field = HomeActivity::class.java.getDeclaredField("appWidgetPicker").apply { isAccessible = true }
                dialog = field.get(activity) as? AppWidgetPickerDialog
            }
            return dialog
        }

        fun dismissFolder() {
            scenario.onActivity { activity ->
                val field = HomeActivity::class.java.getDeclaredField("folderDialog").apply { isAccessible = true }
                (field.get(activity) as? FolderDialog)?.dismiss()
            }
        }

        private fun folderMember(label: String): AccessibilityNodeInfo? =
            find { it.viewIdResourceName?.endsWith(":id/folder_list") == true }?.findVisible { node ->
                node.contentDescription?.toString()?.contains(label) == true && node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK }
            }

        fun folderMemberVisible(label: String): Boolean = folderMember(label) != null

        fun awaitFolderMember(pinId: Long, onlyMember: Boolean = false, expectedLabel: String? = null) {
            try {
                await("The folder member is bound") {
                    val ready = AtomicBoolean(false)
                    scenario.onActivity { activity ->
                        val list = folderGrid(activity)
                        val members = (list?.adapter as? FolderContentsAdapter)?.currentList
                        val ids = members?.map { it.id }
                        val holder = list?.findViewHolderForItemId(pinId)
                        ready.set(list != null && list.isAttachedToWindow && list.isShown &&
                            ids != null && pinId in ids && (!onlyMember || ids.all { it == pinId }) &&
                            (expectedLabel == null || members?.any { it.id == pinId && it.app.label == expectedLabel } == true) &&
                            !list.isLayoutRequested && !list.isComputingLayout && !list.hasPendingAdapterUpdates() &&
                            list.itemAnimator?.isRunning != true && holder?.itemId == pinId &&
                            holder.itemView.isAttachedToWindow && holder.itemView.isShown)
                    }
                    ready.get()
                }
            } catch (error: AssertionError) {
                throw AssertionError("The folder member was not bound; ${folderDiagnostics()}", error)
            }
        }

        fun openFolderMember(label: String, pinId: Long? = null) {
            val folderWindowId: Int
            if (pinId == null) {
                var member: AccessibilityNodeInfo? = null
                await("Waiting for member $label") { folderMember(label).also { member = it } != null }
                val memberNode = requireNotNull(member)
                folderWindowId = memberNode.windowId
                assertTrue(memberNode.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
            } else {
                var windowId = -1
                scenario.onActivity { activity ->
                    val holder = requireNotNull(folderGrid(activity)?.findViewHolderForItemId(pinId))
                    assertEquals(pinId, holder.itemId)
                    val view = holder.itemView
                    assertTrue(view.isAttachedToWindow && view.isShown)
                    windowId = view.createAccessibilityNodeInfo().windowId
                    assertTrue(view.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
                }
                folderWindowId = windowId
            }
            val editLabel = context.getString(R.string.icon_swipe_edit)
            var editButton: AccessibilityNodeInfo? = null
            try {
                await("The folder member Edit option appears") {
                    if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                    editButton = automation.windows.asSequence()
                        .filter { it.isFocused && it.id != folderWindowId }
                        .mapNotNull { it.root }
                        .filter { it.packageName?.toString() == context.packageName }
                        .mapNotNull { root ->
                            val infoLabel = context.getString(R.string.menu_app_info)
                            if (root.findVisible { it.text?.toString() == infoLabel || it.contentDescription?.toString() == infoLabel } == null) {
                                return@mapNotNull null
                            }
                            val edit = root.findVisible { it.text?.toString() == editLabel || it.contentDescription?.toString() == editLabel }
                            generateSequence(edit) { it.parent }.firstOrNull { it.isEnabled && it.isClickable }
                        }
                        .firstOrNull()
                    editButton != null
                }
            } catch (error: AssertionError) {
                throw AssertionError("The folder member Edit option did not appear; ${folderDiagnostics()}", error)
            }
            assertTrue(requireNotNull(editButton).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("The folder member editor opens") { editorHasWindowFocus() && !keyboardVisible() }
        }

        fun accessibilitySwipeFolderMember(label: String, down: Boolean) {
            val action = if (down) R.id.folder_accessibility_swipe_down else R.id.folder_accessibility_swipe_up
            await("The folder member exposes its swipe action") { folderMember(label)?.performAction(action) == true }
        }

        fun swipeFolderMember(label: String, down: Boolean) {
            var bounds: android.graphics.Rect? = null
            await("The folder member is visible") { folderMember(label)?.let { node -> bounds = android.graphics.Rect().also(node::getBoundsInScreen); true } == true }
            val rect = requireNotNull(bounds)
            val x = rect.centerX().toFloat()
            val y = rect.centerY().toFloat()
            val end = y + (if (down) 48f else -48f) * context.resources.displayMetrics.density
            val start = SystemClock.uptimeMillis()
            for ((action, offset, yy) in listOf(Triple(MotionEvent.ACTION_DOWN, 0L, y), Triple(MotionEvent.ACTION_MOVE, 30L, end), Triple(MotionEvent.ACTION_UP, 60L, end))) {
                val event = MotionEvent.obtain(start, start + offset, action, x, yy, 0)
                event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
                try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
            }
        }

        private fun awaitDockTile(slot: Int) {
            await("The dock tile is ready") {
                var ready = false
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val child = dock.getChildAt(DockPages.columnOf(slot))
                    ready = dock.currentPage == DockPages.pageOf(slot) && child is AppIconView &&
                        child.isAttachedToWindow && child.isShown && child.width > 0 && child.height > 0
                }
                ready
            }
        }

        fun openDock(slot: Int) {
            await("The dock is visible and unlocked") {
                var ready = false
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    ready = dock.isShown && !activity.findViewById<WorkspaceView>(R.id.workspace).isLayoutLocked() &&
                        !activity.findViewById<DrawerView>(R.id.drawer).profileAccessPending
                }
                ready
            }
            scenario.onActivity { activity ->
                activity.findViewById<DockView>(R.id.dock).showPage(DockPages.pageOf(slot))
            }
            instrumentation.waitForIdleSync()
            awaitDockTile(slot)
            scenario.onActivity { activity ->
                val dock = activity.findViewById<DockView>(R.id.dock)
                assertTrue(requireNotNull(dock.getChildAt(DockPages.columnOf(slot))).performLongClick())
            }
            click(context.getString(R.string.icon_swipe_edit))
            await("The dock pin editor opens with the keyboard hidden") { editorHasWindowFocus() && !keyboardVisible() }
        }

        fun openDockFolder(slot: Int) {
            scenario.onActivity { it.findViewById<DockView>(R.id.dock).showPage(DockPages.pageOf(slot)) }
            await("The dock folder is ready") {
                var ready = false
                scenario.onActivity { activity ->
                    val dock = activity.findViewById<DockView>(R.id.dock)
                    val child = dock.getChildAt(DockPages.columnOf(slot))
                    ready = dock.isShown && dock.currentPage == DockPages.pageOf(slot) && child?.isShown == true
                }
                ready
            }
            scenario.onActivity { activity -> assertTrue(requireNotNull(activity.findViewById<DockView>(R.id.dock).getChildAt(DockPages.columnOf(slot))).performClick()) }
        }

        fun swipeDock(slot: Int, down: Boolean) {
            scenario.onActivity { activity ->
                activity.findViewById<DockView>(R.id.dock).showPage(DockPages.pageOf(slot))
            }
            instrumentation.waitForIdleSync()
            awaitDockTile(slot)
            scenario.onActivity { activity ->
                val dock = activity.findViewById<DockView>(R.id.dock)
                val child = requireNotNull(dock.getChildAt(DockPages.columnOf(slot)))
                val x = child.left + child.width / 2f - dock.scrollX
                val y = child.top + child.height / 2f - dock.scrollY
                val endY = y + (if (down) 48f else -48f) * activity.resources.displayMetrics.density
                val downTime = SystemClock.uptimeMillis()
                fun send(action: Int, time: Long, eventY: Float) {
                    val event = MotionEvent.obtain(downTime, time, action, x, eventY, 0)
                    try {
                        dock.dispatchTouchEvent(event)
                    } finally {
                        event.recycle()
                    }
                }
                send(MotionEvent.ACTION_DOWN, downTime, y)
                send(MotionEvent.ACTION_MOVE, downTime + 30, endY)
                send(MotionEvent.ACTION_UP, downTime + 60, endY)
            }
        }

        private fun workspaceDiagnostics(cell: Int): String {
            var snapshot = ""
            scenario.onActivity { activity ->
                val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val tile = workspace.findChildForCell(cell)
                val renameHost = HomeActivity::class.java.getDeclaredField("renameHost").apply { isAccessible = true }.get(activity)
                snapshot = "pending=${drawer.profileAccessPending}, eligible=${drawer.eligibleProfileSerials}, " +
                    "content=${workspace.contentAt(cell)}, attached=${tile?.isAttachedToWindow}, shown=${tile?.isShown}, " +
                    "enabled=${tile?.isEnabled}, clickable=${tile?.isClickable}, listener=${tile?.hasOnClickListeners()}, " +
                    "homeFocused=${activity.window.decorView.hasWindowFocus()}, renameHostExists=${renameHost != null}"
            }
            return "$snapshot, windows=${windowDiagnostics()}"
        }

        fun tap(cell: Int, pinId: Long) {
            try {
                await("The workspace pin is ready to tap") {
                    var ready = false
                    scenario.onActivity { activity ->
                        val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                        val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                        val pin = workspace.contentAt(cell) as? CellContent.App
                        val tile = workspace.findChildForCell(cell)
                        ready = !drawer.profileAccessPending && pin?.pinId == pinId &&
                            pin.app.key.userSerial in drawer.eligibleProfileSerials && tile != null &&
                            tile.isAttachedToWindow && tile.isShown && tile.isEnabled && tile.isClickable && tile.hasOnClickListeners()
                    }
                    ready && closed()
                }
            } catch (error: AssertionError) {
                throw AssertionError("The workspace pin was not ready to tap; ${workspaceDiagnostics(cell)}", error)
            }
            var clicked = false
            scenario.onActivity { activity ->
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val pin = workspace.contentAt(cell) as? CellContent.App
                val tile = workspace.findChildForCell(cell)
                if (pin?.pinId == pinId && tile != null && tile.isAttachedToWindow && tile.isShown &&
                    tile.isEnabled && tile.isClickable && tile.hasOnClickListeners()) {
                    clicked = tile.performClick()
                }
            }
            if (!clicked) throw AssertionError("Workspace pin click failed; ${workspaceDiagnostics(cell)}")
        }

        fun awaitSwipeTarget(cell: Int, pinId: Long, target: AppKey?) {
            await("Workspace pin $pinId has swipe target $target") {
                var matches = false
                scenario.onActivity { activity ->
                    val pin = activity.findViewById<WorkspaceView>(R.id.workspace).contentAt(cell) as? CellContent.App
                    matches = pin != null && pin.pinId == pinId && pin.swipeTarget == target
                }
                matches
            }
        }

        fun swipe(cell: Int, down: Boolean = false) {
            scenario.onActivity { activity ->
                val workspace = activity.findViewById<WorkspaceView>(R.id.workspace)
                val child = requireNotNull(workspace.findChildForCell(cell))
                val x = child.left + child.width / 2f
                val y = child.top + child.height / 2f
                val endY = y + (if (down) 48f else -48f) * activity.resources.displayMetrics.density
                val downTime = SystemClock.uptimeMillis()
                fun send(action: Int, time: Long, eventY: Float) {
                    val event = MotionEvent.obtain(downTime, time, action, x, eventY, 0)
                    try {
                        workspace.dispatchTouchEvent(event)
                    } finally {
                        event.recycle()
                    }
                }
                send(MotionEvent.ACTION_DOWN, downTime, y)
                send(MotionEvent.ACTION_MOVE, downTime + 30, endY)
                send(MotionEvent.ACTION_UP, downTime + 60, endY)
            }
        }

        fun setText(text: String) {
            await("Focusing the pin label") { editor()?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
            await("The keyboard opens") { keyboardVisible() }
            val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
            await("Typing the pin label") { editor()?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) == true }
            await("The editor displays the typed label") { editor()?.text?.toString() == text }
        }

        fun hasLabel(label: String): Boolean = find { it.text?.toString() == label || it.contentDescription?.toString() == label } != null

        fun awaitLabel(label: String) {
            await("Waiting for $label") { hasLabel(label) }
        }

        private fun cropRoot(): AccessibilityNodeInfo? {
            if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
            return automation.windows.asSequence()
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }
                .mapNotNull { it.root }
                .firstOrNull { it.packageName?.toString() == context.packageName }
        }

        private fun cropSlider(root: AccessibilityNodeInfo, label: String): AccessibilityNodeInfo? =
            root.findVisible { node ->
                node.isEnabled && node.rangeInfo != null &&
                    node.actionList.any { it.id == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id } &&
                    (node.findVisible { it.contentDescription?.toString() == label } != null ||
                        generateSequence(node.parent) { it.parent }.any { it.contentDescription?.toString() == label })
            }

        private fun scrollCrop(root: AccessibilityNodeInfo, forward: Boolean) {
            val scrolled = root.findVisible { it.isScrollable && it.rangeInfo == null }?.performAction(
                if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD,
            )
            if (scrolled == true) automation.waitForIdle(250, 4_000)
        }

        fun setSlider(label: String, value: Float) {
            val args = Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value) }
            var accepted = false
            await("Setting $label to $value") {
                val root = cropRoot()
                val slider = root?.let { cropSlider(it, label) }
                if (slider == null) {
                    root?.let { scrollCrop(it, true) }
                } else if (!accepted) {
                    accepted = slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id, args)
                }
                val fresh = cropRoot()?.let { cropSlider(it, label) }
                accepted && fresh?.rangeInfo?.current?.let { kotlin.math.abs(it - value) < 0.001f } == true
            }
        }

        fun awaitSliderValue(label: String, value: Float, scrollForward: Boolean) {
            await("Waiting for $label to be $value") {
                val root = cropRoot()
                val slider = root?.let { cropSlider(it, label) }
                if (slider == null) root?.let { scrollCrop(it, scrollForward) }
                slider?.rangeInfo?.current?.let { kotlin.math.abs(it - value) < 0.001f } == true
            }
        }

        fun clickCropSave(label: String) {
            await("Clicking $label in the crop window") {
                val root = cropRoot()
                val node = root?.findVisible { it.text?.toString() == label || it.contentDescription?.toString() == label }
                if (node == null) root?.let { scrollCrop(it, true) }
                val button = generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
            await("The crop finishes and returns to the pin editor") { editorHasWindowFocus() }
        }

        fun awaitProfileDraft(serial: Long, draft: String) {
            await("The available profile restores the focused draft") {
                var available = false
                scenario.onActivity { activity ->
                    val drawer = activity.findViewById<DrawerView>(R.id.drawer)
                    available = !drawer.profileAccessPending && serial in drawer.eligibleProfileSerials
                }
                available && editorHasWindowFocus() && editor()?.text?.toString() == draft
            }
        }

        fun awaitSaveDisabled(message: String) {
            var diagnostic = "not checked"
            try {
                await(message) {
                    var saving = false
                    scenario.onActivity { activity ->
                        val method = HomeActivity::class.java.getDeclaredMethod("getHomeUiState").apply { isAccessible = true }
                        val state = method.invoke(activity)
                        val rename = state?.javaClass?.getDeclaredField("rename")?.apply { isAccessible = true }?.get(state) as? HomeRename
                        saving = rename?.editor?.saving == true
                    }
                    val window = dialogWindow()
                    val root = window?.root
                    val editor = window?.let { windowEditor(it) }
                    val label = context.getString(R.string.icon_swipe_done)
                    val node = root?.findVisible {
                        it.contentDescription?.toString() == label || it.text?.toString()?.equals(label, ignoreCase = true) == true
                    }
                    val ancestors = generateSequence(node) { it.parent }.toList()
                    val details = ancestors.map { ancestor ->
                        val refreshed = ancestor.refresh()
                        "text=${ancestor.text}, description=${ancestor.contentDescription}, enabled=${ancestor.isEnabled}, clickable=${ancestor.isClickable}, refresh=$refreshed"
                    }
                    val target = ancestors.firstOrNull { it.isClickable || it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_CLICK } } ?: node
                    diagnostic = "windowAbsent=${window == null}, editorAbsent=${editor == null}, nodeAbsent=${node == null}, saving=$saving, ancestors=$details"
                    saving && node != null && target != null && !target.isEnabled
                }
            } catch (error: AssertionError) {
                throw AssertionError("$message; $diagnostic; ${folderDiagnostics()}", error)
            }
        }

        fun click(label: String) {
            if ((label == context.getString(R.string.rename_reset) || label == context.getString(android.R.string.cancel)) &&
                dialogWindow() != null
            ) {
                await("Opening the pin editor options") {
                    val title = dialogWindow()?.root?.findVisible { it.text?.toString() == dialogTitle }
                    val target = generateSequence(title) { it.parent }.firstOrNull { node ->
                        node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_LONG_CLICK }
                    }
                    target?.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK) == true
                }
            }
            await("Clicking $label") {
                val node = find { it.text?.toString() == label || it.contentDescription?.toString() == label }
                val button = generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
        }

        fun clickFocused(label: String) {
            await("Clicking $label in the focused window") {
                if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
                val node = automation.windows.asSequence()
                    .filter { it.isFocused }
                    .mapNotNull { it.root }
                    .filter { it.packageName?.toString() == context.packageName }
                    .mapNotNull { root ->
                        root.findVisible { it.text?.toString() == label || it.contentDescription?.toString() == label }
                    }
                    .firstOrNull()
                val button = generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
        }

        fun chooseSwipeApp(app: LauncherApp) {
            val appsLabel = context.getString(R.string.drawer_tab_apps)
            fun searchField() = findInPicker { it.isEditable }
            fun appsTab() = findInPicker {
                it.text?.toString()?.equals(appsLabel, ignoreCase = true) == true ||
                    it.contentDescription?.toString()?.equals(appsLabel, ignoreCase = true) == true
            }
            try {
                await("The picker search field or Apps tab is visible") { searchField() != null || appsTab() != null }
            } catch (error: AssertionError) {
                throw AssertionError("The picker search field or Apps tab was not visible; windows=${windowDiagnostics()}", error)
            }
            if (searchField() == null) {
                val tab = requireNotNull(appsTab())
                val ancestors = generateSequence(tab) { it.parent }.toList()
                if (ancestors.none { it.isSelected }) {
                    val button = requireNotNull(ancestors.firstOrNull { it.isClickable && it.isEnabled })
                    check(button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Could not click the Apps tab" }
                }
            }
            fun writableField() = findInPicker {
                it.isEditable && it.isEnabled &&
                    it.actionList.any { action -> action.id == AccessibilityNodeInfo.ACTION_SET_TEXT }
            }
            await("The picker search field accepts text") { writableField() != null }
            val field = requireNotNull(writableField())
            if (field.text?.toString() != app.label) {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, app.label)
                }
                check(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    "Could not set picker search text; text=${field.text}, enabled=${field.isEnabled}, " +
                        "editable=${field.isEditable}, actions=${field.actionList}, windows=${automation.windows}"
                }
            }
            await("The picker displays the search text") { writableField()?.text?.toString() == app.label }
            fun appRow() = findInPicker {
                it.contentDescription?.toString() == app.accessibilityLabel && it.isEnabled && it.isClickable
            }
            await("The swipe app is visible") { appRow() != null }
            check(requireNotNull(appRow()).performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                "Could not select the swipe app ${app.accessibilityLabel}"
            }
            await("The swipe picker closes after selecting the app") { pickerRoot() == null && editorHasWindowFocus() }
        }

        fun clickPicker(label: String) {
            await("Clicking $label in the picker") {
                val node = findInPicker { it.text?.toString() == label || it.contentDescription?.toString() == label }
                val button = generateSequence(node) { it.parent }.firstOrNull { it.isClickable && it.isEnabled }
                button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
        }

        fun back() {
            await("The pin editor owns Back") { editorHasWindowFocus() }
            val currentEditor = editor()
            lastBackState = "editorSelection=${currentEditor?.textSelectionStart}..${currentEditor?.textSelectionEnd}, " +
                "editorFocused=${currentEditor?.isFocused}, imeVisible=${keyboardVisible()}"
            ParcelFileDescriptor.AutoCloseInputStream(
                automation.executeShellCommand("input keyevent ${KeyEvent.KEYCODE_BACK}"),
            ).use { it.readBytes() }
        }

        fun awaitKeyboardHidden(message: String) {
            await(message) { !keyboardVisible() && editorHasWindowFocus() }
            automation.waitForIdle(250, 10_000)
            await(message) { !keyboardVisible() && editorHasWindowFocus() }
        }

        fun hideKeyboard() {
            try {
                if (keyboardVisible()) back()
                awaitKeyboardHidden("Back hides the keyboard")
            } catch (error: AssertionError) {
                throw AssertionError("Back hides the keyboard; lastBackState=[$lastBackState], imeVisible=${keyboardVisible()}, editorPresent=${editor() != null}, editorHasWindowFocus=${editorHasWindowFocus()}, windows=${windowDiagnostics()}", error)
            }
        }
    }

    companion object {
        private suspend fun awaitState(
            controller: LauncherController,
            message: String,
            predicate: (LauncherUiState) -> Boolean,
        ): LauncherUiState = withTimeoutOrNull(10_000) { controller.state.first(predicate) }
            ?: throw AssertionError("Timed out waiting for $message")

        private fun AccessibilityNodeInfo.findVisible(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            if (isVisibleToUser && predicate(this)) return this
            for (index in 0 until childCount) getChild(index)?.findVisible(predicate)?.let { return it }
            return null
        }

        private fun await(message: String, predicate: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 10_000
            do {
                if (predicate()) return
                SystemClock.sleep(30)
            } while (SystemClock.uptimeMillis() < deadline)
            throw AssertionError(message)
        }
    }
}
