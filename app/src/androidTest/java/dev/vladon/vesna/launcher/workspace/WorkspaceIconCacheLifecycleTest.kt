package dev.vladon.vesna.launcher.workspace

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.system.Os
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.apps.LauncherApp
import dev.vladon.vesna.launcher.data.LauncherDatabase
import dev.vladon.vesna.launcher.data.WorkspaceIconCache
import dev.vladon.vesna.launcher.platform.AppDiscovery
import dev.vladon.vesna.launcher.platform.AppLauncher
import dev.vladon.vesna.launcher.platform.PackageEvent
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceIconCacheLifecycleTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val root = File(context.filesDir, "qa-icon-cache-${UUID.randomUUID()}").apply { check(mkdirs()) }
    private val cacheContext = object : ContextWrapper(context) {
        override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
        override fun getCacheDir(): File = error("Icon staging must not use cacheDir")
        override fun getNoBackupFilesDir(): File = File(root, "temporary").apply { mkdirs() }
    }
    private val artworkDir get() = File(cacheContext.filesDir, "icon_cache")

    @After
    fun cleanUp() {
        check(root.name.startsWith("qa-icon-cache-"))
        root.deleteRecursively()
    }

    @Test
    fun saveRemovesObsoleteAndOrphanedArtworkButKeepsOtherFiles() {
        val cache = WorkspaceIconCache(cacheContext)
        val first = app("first", Color.RED)
        val second = app("second", Color.BLUE)
        cache.save(listOf(first, second), setOf(first.key, second.key), refreshArtwork = true)
        assertEquals(Os.stat(cacheContext.filesDir.absolutePath).st_gid, Os.stat(artwork(first).absolutePath).st_gid)
        assertEquals(setOf(first.key, second.key), cache.load(setOf(first.key, second.key)).map { it.key }.toSet())

        val orphan = File(artworkDir, "12_qa.orphan_Main.png").apply { writeBytes(artwork(second).readBytes()) }
        val unrelated = File(artworkDir, "unrelated.png").apply { writeText("not a cache entry") }
        val notes = File(artworkDir, "0_notes.txt").apply { writeText("keep") }
        val numberedImage = File(artworkDir, "2024_vacation_photo.png").apply { writeText("keep") }
        cache.save(listOf(first), setOf(first.key), refreshArtwork = true)
        assertTrue(artwork(first).exists())
        assertFalse(artwork(second).exists())
        assertFalse(orphan.exists())
        assertTrue(unrelated.exists())
        assertTrue(notes.exists())
        assertTrue(numberedImage.exists())

        // A pending or inaccessible app must keep its saved-layout artwork.
        cache.save(listOf(first.copy(icon = null)), setOf(first.key), refreshArtwork = true)
        assertEquals(listOf(first.key), cache.load(setOf(first.key)).map { it.key })
        cache.save(emptyList(), emptySet(), refreshArtwork = true)
        assertFalse(artwork(first).exists())
        assertTrue(unrelated.exists())

        val outside = File(cacheContext.filesDir, "outside.png").apply { writeText("outside") }
        File(artworkDir, "index.json").writeText(
            """[{"k":"0/qa.first/Main","l":"forged","f":"../outside.png"}]""",
        )
        assertTrue(cache.load(setOf(first.key)).isEmpty())
        cache.save(emptyList(), emptySet(), refreshArtwork = true)
        assertEquals("outside", outside.readText())
    }

    @Test
    fun failedStagingStillPrunesRemovedArtworkAndTheOldIndex() {
        val cache = WorkspaceIconCache(cacheContext)
        val kept = app("kept", Color.RED)
        val removed = app("removed", Color.BLUE)
        cache.save(listOf(kept, removed), setOf(kept.key, removed.key), refreshArtwork = true)
        val staging = cacheContext.noBackupFilesDir
        assertTrue(staging.delete())
        staging.writeText("not a directory")

        cache.save(listOf(kept), setOf(kept.key), refreshArtwork = true)
        assertFalse(artwork(removed).exists())
        assertTrue(artwork(kept).exists())
        assertFalse(File(artworkDir, "index.json").exists())

        assertTrue(staging.delete())
        assertTrue(staging.mkdir())
        cache.save(listOf(kept), setOf(kept.key), refreshArtwork = false)
        assertEquals(listOf(kept.key), cache.load(setOf(kept.key)).map { it.key })
    }

    @Test
    fun layoutSavesOnlyEncodeNewOrPreviouslyFailedArtwork() {
        val cache = WorkspaceIconCache(cacheContext)
        val firstIcon = CountingDrawable(Color.RED)
        val secondIcon = CountingDrawable(Color.BLUE)
        val first = LauncherApp(AppKey("qa.first", "Main"), "first", firstIcon)
        val second = LauncherApp(AppKey("qa.second", "Main"), "second", secondIcon)
        val apps = listOf(first, second)
        cache.save(apps, setOf(first.key), refreshArtwork = true)
        assertEquals(1, firstIcon.draws)
        cache.save(apps, setOf(first.key, second.key), refreshArtwork = false)
        assertEquals(1, firstIcon.draws)
        assertEquals(1, secondIcon.draws)
        cache.save(apps, setOf(second.key), refreshArtwork = false)
        assertEquals(1, secondIcon.draws)

        val updated = second.copy(label = "updated")
        secondIcon.failNext = true
        cache.save(listOf(updated), setOf(second.key), refreshArtwork = true)
        assertEquals("second", cache.load(setOf(second.key)).single().label)
        cache.save(listOf(updated), setOf(second.key), refreshArtwork = false)
        assertEquals("updated", cache.load(setOf(second.key)).single().label)
        assertEquals(3, secondIcon.draws)
    }

    @Test(timeout = 20_000)
    fun firstSeedAndSubsequentLayoutChangesUpdateTheCache() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa-icon-layout-${UUID.randomUUID()}"
        val job = Job()
        val scope = CoroutineScope(job + Dispatchers.Default)
        try {
            val repository = WorkspaceRepository(
                db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
            )
            val first = app("first", Color.RED)
            val second = app("second", Color.BLUE)
            val third = app("third", Color.GREEN)
            val discovery = FakeDiscovery(listOf(first, second))
            val cache = WorkspaceIconCache(cacheContext)
            val controller = LauncherController(
                scope, discovery, AppLauncher(context), repository, cache, db.widgetDao(), MutableSharedFlow<PackageEvent>(),
            )
            val allKeys = setOf(first.key, second.key, third.key)
            awaitCache(cache, allKeys, setOf(first.key, second.key))

            discovery.apps = listOf(first, second, third)
            controller.refreshCatalogue()
            withTimeout(10_000) { controller.state.first { state -> state.apps.any { it.key == third.key && it.icon != null } } }
            val shortcut = first.copy(key = first.key.copy(shortcutId = "action"), label = "Action")
            assertTrue(repository.insertWorkspaceAt(shortcut, 2))
            assertTrue(repository.insertWorkspaceAt(third, 0))
            awaitCache(cache, allKeys, allKeys)
            val callsAfterRefresh = discovery.calls.get()

            val firstPin = repository.savedLayout.first().items.single { it.key == first.key }
            repository.removeFromDock(firstPin.id)
            awaitCache(cache, allKeys, setOf(second.key, third.key))
            assertFalse(artwork(first).exists())

            // A duplicate remains cached until its last placement is removed.
            assertTrue(repository.insertWorkspaceAt(second, 1))
            val secondPin = repository.savedLayout.first().items.single { it.key == second.key && it.container == Container.DOCK }
            repository.removeFromDock(secondPin.id)
            repository.savedLayout.first { saved -> saved.items.any { it.key == second.key && it.container == Container.WORKSPACE } && saved.items.none { it.key == second.key && it.container == Container.DOCK } }
            assertEquals(setOf(second.key, third.key), cache.load(allKeys).map { it.key }.toSet())
            repository.removeFromWorkspace(second, 1)
            awaitCache(cache, allKeys, setOf(third.key))
            assertFalse(artwork(second).exists())
            assertEquals(callsAfterRefresh, discovery.calls.get())
        } finally {
            job.cancelAndJoin()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    @Test(timeout = 20_000)
    fun layoutRemovalAndRefreshWinOverAnInFlightSave() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, LauncherDatabase::class.java)
            .addCallback(LauncherDatabase.DEFAULT_PAGE_SEED_CALLBACK).build()
        val prefsName = "qa-icon-race-${UUID.randomUUID()}"
        val job = Job()
        val scope = CoroutineScope(job + Dispatchers.Default)
        val slowIcon = BlockingDrawable()
        try {
            val repository = WorkspaceRepository(
                db.workspaceItemDao(), db, db.folderDao(), context.getSharedPreferences(prefsName, Context.MODE_PRIVATE),
            )
            val removed = LauncherApp(AppKey("qa.removed", "Main"), "Removed", slowIcon)
            val kept = app("kept", Color.BLUE)
            val discovery = FakeDiscovery(listOf(removed, kept))
            val cache = WorkspaceIconCache(cacheContext)
            val events = MutableSharedFlow<PackageEvent>()
            val controller = LauncherController(
                scope, discovery, AppLauncher(context), repository, cache, db.widgetDao(), events,
            )
            events.subscriptionCount.first { it > 0 }
            assertTrue(withContext(Dispatchers.IO) { slowIcon.entered.await(10, TimeUnit.SECONDS) })
            val concurrentRead = CompletableDeferred<List<LauncherApp>>()
            scope.launch(Dispatchers.IO) { concurrentRead.complete(cache.load(setOf(removed.key, kept.key))) }
            assertTrue(withTimeout(2_000) { concurrentRead.await() }.isEmpty())
            val removedPin = repository.savedLayout.first().items.single { it.key == removed.key }
            repository.removeFromDock(removedPin.id)
            val updated = kept.copy(label = "Updated", icon = ColorDrawable(Color.GREEN))
            discovery.apps = listOf(removed, updated)
            events.emit(PackageEvent.CatalogueChanged)
            withTimeout(10_000) { controller.state.first { state -> state.apps.any { it.key == kept.key && it.label == "Updated" } } }
            slowIcon.release.countDown()

            awaitCache(cache, setOf(removed.key, kept.key), setOf(kept.key), label = "Updated")
            assertEquals(Color.GREEN, (cache.load(setOf(kept.key)).single().icon as BitmapDrawable).bitmap.getPixel(0, 0))
            assertFalse(artwork(removed).exists())
        } finally {
            slowIcon.release.countDown()
            job.cancelAndJoin()
            db.close()
            context.deleteSharedPreferences(prefsName)
        }
    }

    private fun app(name: String, color: Int) = LauncherApp(AppKey("qa.$name", "Main"), name, ColorDrawable(color))

    private fun artwork(app: LauncherApp) = File(artworkDir, "${app.key.userSerial}_${app.key.packageName}_${app.key.className}.png")

    private suspend fun awaitCache(cache: WorkspaceIconCache, all: Set<AppKey>, expected: Set<AppKey>, label: String? = null) {
        withTimeout(10_000) {
            while (true) {
                val loaded = withContext(Dispatchers.IO) { cache.load(all) }
                if (loaded.map { it.key }.toSet() == expected && (label == null || loaded.single().label == label)) return@withTimeout
                delay(20)
            }
        }
    }

    private class FakeDiscovery(@Volatile var apps: List<LauncherApp>) : AppDiscovery {
        val calls = AtomicInteger()

        override fun discover(decodeIconsFor: Set<AppKey>?): List<LauncherApp> {
            calls.incrementAndGet()
            return apps.map { app ->
                if (decodeIconsFor == null || app.key in decodeIconsFor) app else app.copy(icon = null)
            }
        }

        override fun isPackageConfirmedInstalled(packageName: String, userSerial: Long) = true
    }

    private class CountingDrawable(private val color: Int) : Drawable() {
        var draws = 0
        var failNext = false

        override fun draw(canvas: Canvas) {
            draws++
            if (failNext) {
                failNext = false
                error("simulated artwork failure")
            }
            canvas.drawColor(color)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
        override fun getIntrinsicWidth() = 1
        override fun getIntrinsicHeight() = 1
    }

    private class BlockingDrawable : Drawable() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)

        override fun draw(canvas: Canvas) {
            entered.countDown()
            check(release.await(10, TimeUnit.SECONDS))
            canvas.drawColor(Color.RED)
        }

        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
        override fun getIntrinsicWidth() = 1
        override fun getIntrinsicHeight() = 1
    }
}
