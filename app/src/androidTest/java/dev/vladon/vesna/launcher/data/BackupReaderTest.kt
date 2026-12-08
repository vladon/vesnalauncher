package dev.vladon.vesna.launcher.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupReaderTest {
    private lateinit var cache: File
    private lateinit var database: ByteArray
    private val preferences = """<?xml version="1.0" encoding="utf-8"?><map><int name="desktop_grid_cols" value="4"/><int name="desktop_grid_rows" value="5"/><string name="desktop_grid">4x5 subgrid</string></map>""".toByteArray()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        cache = Files.createTempDirectory(context.cacheDir.toPath(), "backup-reader-test-").toFile()
        val file = File(cache, "fixture.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE favorites (_id INTEGER, itemType INTEGER, container INTEGER, screen INTEGER, cellX REAL, cellY REAL, title TEXT, intent TEXT, icon BLOB)")
            db.execSQL("INSERT INTO favorites VALUES (1, 0, -100, 0, 1, 2, 'Fixture', '#Intent;component=fixture/.Main;end', NULL)")
            db.execSQL("CREATE TABLE workspaceScreens (_id INTEGER, screenRank INTEGER)")
            db.execSQL("INSERT INTO workspaceScreens VALUES (0, 0)")
        }
        database = file.readBytes()
        assertTrue(SQLiteDatabase.deleteDatabase(file))
    }

    @After
    fun tearDown() {
        cache.deleteRecursively()
    }

    @Test
    fun validNovaFixtureImportsAndCleansUp() = runBlocking {
        val backup = archive("nested/device.nova.db" to database, "nested/nova.xml" to preferences)
        val snapshot = NovaBackupReader.read(cache) {
            assertFalse(Thread.currentThread() === Looper.getMainLooper().thread)
            backup.inputStream()
        }
        assertEquals(4, snapshot.columns)
        assertEquals(5, snapshot.rows)
        assertTrue(snapshot.subgrid)
        assertEquals("fixture", snapshot.pins.single().packageName)
        assertEquals("fixture.Main", snapshot.pins.single().className)
        assertNoTemporaryFiles()
    }

    @Test
    fun sqliteWithoutProfileColumnImportsOnlyPersonalExplicitShortcuts() = runBlocking {
        val file = File(cache, "shortcuts.db")
        file.writeBytes(database)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent) VALUES (2,6,-100,0,2,2,'Shortcut','#Intent;component=shortcut/.Main;S.shortcut_id=shortcut-id;end')")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent) VALUES (3,0,-100,0,3,2,'Suffix','#Intent;component=suffix/.Main#11;end')")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent) VALUES (4,0,-100,0,0,3,'Profile','#Intent;component=profile/.Main;l.profile=11;end')")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent) VALUES (5,0,-100,0,1,3,'Duplicate','#Intent;component=duplicate/.Main#0;component=duplicate/.Main#11;end')")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent) VALUES (6,1,-100,0,2,3,'Legacy','#Intent;component=legacy/.Main;end')")
        }
        val backup = archive("nova.db" to file.readBytes(), "nova.xml" to preferences)
        assertTrue(SQLiteDatabase.deleteDatabase(file))
        val snapshot = NovaBackupReader.read(cache) { backup.inputStream() }
        assertEquals(setOf("fixture", "shortcut"), snapshot.pins.map { it.packageName }.toSet())
        assertEquals(2, snapshot.pins.size)
        assertEquals("shortcut-id", snapshot.pins.single { it.packageName == "shortcut" }.shortcutId)
        assertNoTemporaryFiles()
    }

    @Test
    fun sqliteProfileIdsDoNotBecomePersonalPins() = runBlocking {
        val file = File(cache, "profiles.db")
        file.writeBytes(database)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("ALTER TABLE favorites ADD COLUMN profileId INTEGER")
            db.execSQL("UPDATE favorites SET profileId = 0 WHERE _id = 1")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (2,0,-100,0,2,2,'Personal','#Intent;component=personal/.Main;end',-1)")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (3,0,-100,0,3,2,'Work','#Intent;component=work/.Main;end',11)")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (4,0,-101,0,0,0,'Large','#Intent;component=large/.Main;end',4294967296)")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (5,0,-100,0,0,3,'Unknown','#Intent;component=unknown/.Main;end',-2)")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (6,0,-100,0,1,3,'Null','#Intent;component=nullable/.Main;end',NULL)")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (7,0,-100,0,2,3,'Invalid','#Intent;component=invalid/.Main;end','not-a-serial')")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (8,2,-100,0,3,3,'Work folder','',11)")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (9,0,8,0,0,0,'Member','#Intent;component=member/.Main;end',0)")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (10,0,-100,0,0,4,'Suffix','#Intent;component=suffix/.Main#11;l.profile=0;end',0)")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (11,0,-100,0,1,4,'Conflict','#Intent;component=conflict/.Main#0;i.userid=11;end',-1)")
            db.execSQL("INSERT INTO favorites (_id,itemType,container,screen,cellX,cellY,title,intent,profileId) VALUES (12,0,-100,0,2,4,'Duplicate','#Intent;component=duplicate/.Main#0;component=duplicate/.Main#11;end',0)")
        }
        val backup = archive("nova.db" to file.readBytes(), "nova.xml" to preferences)
        assertTrue(SQLiteDatabase.deleteDatabase(file))
        val snapshot = NovaBackupReader.read(cache) { backup.inputStream() }
        assertEquals(setOf("fixture", "personal"), snapshot.pins.map { it.packageName }.toSet())
        assertTrue(snapshot.dock.isEmpty())
        assertTrue(snapshot.folders.isEmpty())
        assertNoTemporaryFiles()
    }

    @Test
    fun oversizedLayoutTextIsRejectedWithoutLeavingFiles() = runBlocking {
        val file = File(cache, "large-text.db")
        file.writeBytes(database)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE favorites SET title = ?", arrayOf("x".repeat(16_385)))
        }
        val backup = archive("nova.db" to file.readBytes(), "nova.xml" to preferences)
        assertTrue(SQLiteDatabase.deleteDatabase(file))
        rejected(backup, message = "Nova backup contains too much layout text")
    }

    @Test
    fun ignoresUnneededLargeIconBlobs() = runBlocking {
        val file = File(cache, "with-icon.db")
        file.writeBytes(database)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE favorites SET icon = zeroblob(3145728)")
        }
        val backup = archive("backup.db" to file.readBytes(), "nova.xml" to preferences)
        assertTrue(SQLiteDatabase.deleteDatabase(file))
        assertEquals("fixture", NovaBackupReader.read(cache) { backup.inputStream() }.pins.single().packageName)
        assertNoTemporaryFiles()
    }

    @Test
    fun jsonLimitAcceptsExactBytesAndRejectsOneMore() = runBlocking {
        val json = """{"version":3,"columns":4,"rows":5,"seeded":true,"pages":[0],"dock":[],"folders":[],"pins":[{"package":"fixture","class":"fixture.Main","page":0,"cell":0}]}""".toByteArray()
        val limits = BackupReadLimits(jsonBytes = json.size.toLong())
        assertEquals("fixture", LayoutBackupReader.readJson(limits) { json.inputStream() }.pins.single().packageName)
        try {
            LayoutBackupReader.readJson(limits) { (json + byteArrayOf(' '.code.toByte())).inputStream() }
            fail("A JSON document one byte over the limit must be rejected")
        } catch (expected: LayoutSnapshotException) {
            assertEquals("Backup exceeds size limit", expected.message)
        }
        assertNoTemporaryFiles()
    }

    @Test
    fun archiveLimitsAcceptExactBytesAndRejectOneMore() = runBlocking {
        val ignored = ByteArray(32 * 1024) { 7 }
        val backup = archive("nova.db" to database, "nova.xml" to preferences, "ignored.dat" to ignored)
        val centralDirectorySize = ByteBuffer.wrap(backup).order(ByteOrder.LITTLE_ENDIAN).getInt(backup.size - 10).toLong() and 0xffffffffL
        val limits = BackupReadLimits(
            archiveBytes = backup.size.toLong(),
            directoryBytes = centralDirectorySize,
            databaseBytes = database.size.toLong(),
            xmlBytes = preferences.size.toLong(),
            entryBytes = ignored.size.toLong(),
            totalBytes = (database.size + preferences.size + ignored.size).toLong(),
            entries = 3,
        )
        assertEquals("fixture", NovaBackupReader.read(cache, limits) { backup.inputStream() }.pins.single().packageName)
        assertNoTemporaryFiles()
        rejected(backup, limits.copy(archiveBytes = limits.archiveBytes - 1), "Backup exceeds size limit")
        rejected(backup, limits.copy(directoryBytes = limits.directoryBytes - 1), "Backup exceeds size limit")
        rejected(backup, limits.copy(databaseBytes = limits.databaseBytes - 1), "Backup exceeds size limit")
        rejected(backup, limits.copy(xmlBytes = limits.xmlBytes - 1), "Backup exceeds size limit")
        rejected(backup, limits.copy(entryBytes = limits.entryBytes - 1), "Backup exceeds size limit")
        rejected(backup, limits.copy(totalBytes = limits.totalBytes - 1), "Backup exceeds size limit")
        rejected(backup, limits.copy(entries = 2), "Nova archive has too many entries")
    }

    @Test
    fun zip64AndZipCommentsRemainSupported() = runBlocking {
        val original = archive("nova.db" to database, "nova.xml" to preferences)
        val zip64 = asZip64(original)
        assertEquals("fixture", NovaBackupReader.read(cache) { zip64.inputStream() }.pins.single().packageName)
        val comment = "public-format fixture".toByteArray()
        val commented = original.copyOf(original.size + comment.size)
        commented[original.size - 2] = comment.size.toByte()
        commented[original.size - 1] = (comment.size ushr 8).toByte()
        comment.copyInto(commented, original.size)
        assertEquals("fixture", NovaBackupReader.read(cache) { commented.inputStream() }.pins.single().packageName)
        assertNoTemporaryFiles()
    }

    @Test
    fun deeplyNestedJsonIsRejectedBeforeParsing() = runBlocking {
        val json = ("{\"ignored\":" + "[".repeat(65) + "0" + "]".repeat(65) + "}").toByteArray()
        try {
            LayoutBackupReader.readJson { json.inputStream() }
            fail("A deeply nested snapshot must be rejected")
        } catch (expected: LayoutSnapshotException) {
            assertEquals("Layout snapshot is nested too deeply", expected.message)
        }
    }

    @Test
    fun excessiveJsonEntriesAreRejectedBeforeParsing() = runBlocking {
        val json = ("{\"ignored\":[" + "{},".repeat(65_537) + "{}]}").toByteArray()
        try {
            LayoutBackupReader.readJson { json.inputStream() }
            fail("A snapshot with too many entries must be rejected")
        } catch (expected: LayoutSnapshotException) {
            assertEquals("Layout snapshot has too many entries", expected.message)
        }
    }

    @Test
    fun compressedBombsCannotLieAboutRelevantOrSkippedEntrySizes() = runBlocking {
        val bomb = ByteArray(64 * 1024) { 'A'.code.toByte() }
        val databaseBomb = archive("nova.db" to bomb)
        val xmlBomb = archive("nova.db" to database, "nova.xml" to bomb)
        val skippedBomb = archive("nova.db" to database, "ignored.dat" to bomb)
        val limits = BackupReadLimits(databaseBytes = database.size.toLong(), xmlBytes = 1024, entryBytes = 32 * 1024)
        assertTrue(databaseBomb.size < bomb.size)
        rejected(withCentralSize(databaseBomb, "nova.db", 1), limits)
        rejected(withCentralSize(xmlBomb, "nova.xml", 1), limits)
        rejected(withCentralSize(skippedBomb, "ignored.dat", 1), limits)
    }

    @Test
    fun truncatedArchiveMalformedDatabaseAndMalformedXmlAreRejected() = runBlocking {
        val valid = archive("nova.db" to database, "nova.xml" to preferences)
        rejected(valid.copyOf(valid.size - 1))
        rejected(archive("nova.db" to "not a database".toByteArray()))
        rejected(archive("nova.db" to database, "nova.xml" to "<map><string name=\"desktop_grid\">4x5".toByteArray()))
        rejected(archive("nova.db" to database, "nova.xml" to "<!DOCTYPE map [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><map><string name='desktop_grid'>&x;</string></map>".toByteArray()))
    }

    @Test
    fun traversalEntriesAreRejectedWithoutWritingOutsideCache() = runBlocking {
        rejected(archive("nova.db" to database, "../escaped" to byteArrayOf(1)))
        rejected(archive("nova.db" to database, "..\\escaped" to byteArrayOf(1)))
        assertFalse(File(cache.parentFile, "escaped").exists())
    }

    @Test
    fun ioFailureClosesInputAndRemovesTemporaryFiles() = runBlocking {
        val closed = AtomicBoolean(false)
        val input = object : InputStream() {
            private var first = true
            override fun read(): Int = throw IOException("unavailable")
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                if (!first) throw IOException("unavailable")
                first = false
                bytes[offset] = 1
                return 1
            }
            override fun close() { closed.set(true) }
        }
        try {
            NovaBackupReader.read(cache) { input }
            fail("A failed document read must be rejected")
        } catch (expected: LayoutSnapshotException) {
            assertEquals("Could not read backup", expected.message)
        }
        assertTrue(closed.get())
        assertNoTemporaryFiles()
    }

    @Test
    fun cancellationClosesInputAndRemovesTemporaryFiles() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val closed = AtomicBoolean(false)
        val input = object : InputStream() {
            override fun read(): Int = throw AssertionError("Unexpected single-byte read")
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                started.complete(Unit)
                while (true) {
                    try {
                        release.await()
                        return -1
                    } catch (_: InterruptedException) {
                        // Keep waiting until the stream is closed.
                    }
                }
            }
            override fun close() { closed.set(true); release.countDown() }
        }
        val task = async { NovaBackupReader.read(cache) { input } }
        try {
            withTimeout(5_000) { started.await() }
            assertTrue(cache.listFiles().orEmpty().isNotEmpty())
            task.cancel()
            withTimeout(5_000) { task.join() }
        } finally {
            release.countDown()
        }
        try {
            task.await()
            fail("Cancellation must propagate")
        } catch (_: CancellationException) { }
        assertTrue(closed.get())
        assertNoTemporaryFiles()
    }

    private suspend fun rejected(
        bytes: ByteArray,
        limits: BackupReadLimits = BackupReadLimits(),
        message: String? = null,
    ) {
        try {
            NovaBackupReader.read(cache, limits) { bytes.inputStream() }
            fail("Invalid backup must be rejected")
        } catch (expected: LayoutSnapshotException) {
            if (message != null) assertEquals(message, expected.message)
        }
        assertNoTemporaryFiles()
    }

    private fun assertNoTemporaryFiles() {
        assertEquals(emptyList<String>(), cache.list().orEmpty().toList())
    }

    private fun archive(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun asZip64(original: ByteArray): ByteArray {
        val end = original.size - 22
        val old = ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN)
        val entries = (old.getShort(end + 10).toInt() and 0xffff).toLong()
        val directorySize = old.getInt(end + 12).toLong() and 0xffffffffL
        val directoryOffset = old.getInt(end + 16).toLong() and 0xffffffffL
        val records = ByteBuffer.allocate(56 + 20 + 22).order(ByteOrder.LITTLE_ENDIAN)
        records.putInt(0x06064b50).putLong(44).putShort(45.toShort()).putShort(45.toShort())
        records.putInt(0).putInt(0).putLong(entries).putLong(entries).putLong(directorySize).putLong(directoryOffset)
        records.putInt(0x07064b50).putInt(0).putLong(end.toLong()).putInt(1)
        records.putInt(0x06054b50).putShort(0.toShort()).putShort(0.toShort())
        records.putShort((-1).toShort()).putShort((-1).toShort()).putInt(-1).putInt(-1).putShort(0.toShort())
        return original.copyOfRange(0, end) + records.array()
    }

    private fun withCentralSize(archive: ByteArray, name: String, size: Int): ByteArray {
        val bytes = archive.copyOf()
        val encodedName = name.toByteArray()
        for (offset in 0..bytes.size - 46) {
            if (bytes[offset] != 0x50.toByte() || bytes[offset + 1] != 0x4b.toByte() ||
                bytes[offset + 2] != 0x01.toByte() || bytes[offset + 3] != 0x02.toByte()
            ) continue
            val length = (bytes[offset + 28].toInt() and 255) or ((bytes[offset + 29].toInt() and 255) shl 8)
            if (length != encodedName.size || offset + 46 + length > bytes.size ||
                !encodedName.indices.all { bytes[offset + 46 + it] == encodedName[it] }
            ) continue
            repeat(4) { bytes[offset + 24 + it] = (size ushr (8 * it)).toByte() }
            return bytes
        }
        throw AssertionError("Central directory entry not found")
    }
}
