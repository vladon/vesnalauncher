package dev.vladon.vesna.launcher.data

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.CRC32
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

internal const val LAYOUT_MAX_JSON_BYTES = 2 * 1024 * 1024

/** Limits apply to bytes actually read, not sizes supplied by a document or ZIP entry. */
internal data class BackupReadLimits(
    val jsonBytes: Long = LAYOUT_MAX_JSON_BYTES.toLong(),
    val archiveBytes: Long = 64L * 1024 * 1024,
    val directoryBytes: Long = 1024L * 1024,
    val entryBytes: Long = 128L * 1024 * 1024,
    val databaseBytes: Long = 128L * 1024 * 1024,
    val xmlBytes: Long = 2L * 1024 * 1024,
    val totalBytes: Long = 128L * 1024 * 1024,
    val entries: Int = 256,
)

internal object LayoutBackupReader {
    suspend fun readJson(
        limits: BackupReadLimits = BackupReadLimits(),
        open: () -> InputStream?,
    ): LayoutSnapshot = readBackup(open) { input, checkCancelled ->
        val bytes = ByteArrayOutputStream()
        input.copyBounded(bytes, limits.jsonBytes, checkCancelled)
        checkCancelled()
        val text = bytes.toString(Charsets.UTF_8.name())
        var depth = 0
        var entries = 0
        var quote = '\u0000'
        var escaped = false
        for (character in text) {
            if (quote != '\u0000') {
                if (escaped) escaped = false
                else if (character == '\\') escaped = true
                else if (character == quote) quote = '\u0000'
            } else {
                when (character) {
                    '"', '\'' -> quote = character
                    '{', '[' -> {
                        if (++entries > 65_536) throw LayoutSnapshotException("Layout snapshot has too many entries")
                        if (++depth > 64) throw LayoutSnapshotException("Layout snapshot is nested too deeply")
                    }
                    ',' -> if (++entries > 65_536) throw LayoutSnapshotException("Layout snapshot has too many entries")
                    '}', ']' -> if (--depth < 0) throw LayoutSnapshotException("Invalid layout snapshot")
                }
            }
        }
        checkCancelled()
        LayoutSnapshot.fromJson(text)
    }
}

/** Opens, consumes and closes the selected document away from the main thread. */
internal suspend fun <T> readBackup(open: () -> InputStream?, read: (InputStream, () -> Unit) -> T): T =
    coroutineScope {
        val activeInput = AtomicReference<InputStream?>()
        val task = async(Dispatchers.IO) {
            val context = currentCoroutineContext()
            try {
                runInterruptible {
                    context.ensureActive()
                    val input = open() ?: throw LayoutSnapshotException("Could not open backup")
                    input.use {
                        activeInput.set(it)
                        try {
                            context.ensureActive()
                            read(it) { context.ensureActive() }
                        } finally {
                            activeInput.compareAndSet(it, null)
                        }
                    }
                }.also { context.ensureActive() }
            } catch (error: IOException) {
                context.ensureActive()
                throw LayoutSnapshotException("Could not read backup", error)
            } catch (error: SecurityException) {
                context.ensureActive()
                throw LayoutSnapshotException("Could not read backup", error)
            }
        }
        try {
            task.await()
        } finally {
            if (!task.isCompleted) withContext(NonCancellable + Dispatchers.IO) {
                try {
                    activeInput.getAndSet(null)?.close()
                } catch (_: IOException) {
                    // Cancellation must still wait for the reader's own cleanup.
                }
            }
        }
    }

internal class BackupByteBudget(var remaining: Long)

/** Copies through EOF, enforcing both the individual and shared decompressed limits. */
internal fun InputStream.copyBounded(
    output: OutputStream?,
    limit: Long,
    checkCancelled: () -> Unit,
    total: BackupByteBudget? = null,
    crc: CRC32? = null,
): Long {
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    var copied = 0L
    while (true) {
        checkCancelled()
        val count = read(buffer)
        if (count < 0) return copied
        if (count.toLong() > limit - copied || (total != null && count.toLong() > total.remaining)) {
            throw LayoutSnapshotException("Backup exceeds size limit")
        }
        output?.write(buffer, 0, count)
        crc?.update(buffer, 0, count)
        copied += count
        if (total != null) total.remaining -= count
    }
}

internal fun checkZipDirectory(file: File, limits: BackupReadLimits) {
    RandomAccessFile(file, "r").use { archive ->
        val length = archive.length()
        val tail = ByteArray(minOf(length, 65_557L).toInt())
        archive.seek(length - tail.size)
        archive.readFully(tail)
        val buffer = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        var end = tail.size - 22
        while (end >= 0) {
            if (buffer.getInt(end) == 0x06054b50 &&
                end + 22 + (buffer.getShort(end + 20).toInt() and 0xffff) == tail.size
            ) break
            end--
        }
        if (end < 0) throw LayoutSnapshotException("Invalid Nova archive")
        fun shortAt(offset: Int) = buffer.getShort(offset).toInt() and 0xffff
        fun intAt(offset: Int) = buffer.getInt(offset).toLong() and 0xffffffffL
        if (shortAt(end + 4) != 0 || shortAt(end + 6) != 0) {
            throw LayoutSnapshotException("Invalid Nova archive")
        }
        var entries = shortAt(end + 10).toLong()
        var directorySize = intAt(end + 12)
        val zip64 = shortAt(end + 8) == 0xffff || entries == 0xffffL ||
            directorySize == 0xffffffffL || intAt(end + 16) == 0xffffffffL
        if (zip64) {
            val locatorPosition = length - tail.size + end - 20
            if (locatorPosition < 0) throw LayoutSnapshotException("Invalid Nova archive")
            val locatorBytes = ByteArray(20)
            archive.seek(locatorPosition)
            archive.readFully(locatorBytes)
            val locator = ByteBuffer.wrap(locatorBytes).order(ByteOrder.LITTLE_ENDIAN)
            val recordPosition = locator.getLong(8)
            if (locator.getInt(0) != 0x07064b50 || locator.getInt(4) != 0 ||
                locator.getInt(16) != 1 || recordPosition < 0 || recordPosition > locatorPosition - 56
            ) throw LayoutSnapshotException("Invalid Nova archive")
            val recordBytes = ByteArray(56)
            archive.seek(recordPosition)
            archive.readFully(recordBytes)
            val record = ByteBuffer.wrap(recordBytes).order(ByteOrder.LITTLE_ENDIAN)
            val recordSize = record.getLong(4)
            if (record.getInt(0) != 0x06064b50 || recordSize < 44 ||
                recordSize > locatorPosition - recordPosition - 12 ||
                record.getInt(16) != 0 || record.getInt(20) != 0 ||
                record.getLong(24) != record.getLong(32)
            ) throw LayoutSnapshotException("Invalid Nova archive")
            entries = record.getLong(32)
            directorySize = record.getLong(40)
        } else if (shortAt(end + 8).toLong() != entries) {
            throw LayoutSnapshotException("Invalid Nova archive")
        }
        if (entries < 0 || directorySize < 0) throw LayoutSnapshotException("Invalid Nova archive")
        if (entries > limits.entries) throw LayoutSnapshotException("Nova archive has too many entries")
        if (directorySize > limits.directoryBytes) throw LayoutSnapshotException("Backup exceeds size limit")
    }
}
