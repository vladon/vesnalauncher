package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.util.AtomicFile
import dev.vladon.vesna.launcher.data.PIN_ICON_IMAGE_EDGE
import dev.vladon.vesna.launcher.data.PIN_ICON_MAX_IMAGE_BYTES
import dev.vladon.vesna.launcher.data.PinIconOverride
import dev.vladon.vesna.launcher.data.encode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.Base64
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException

private const val MAX_INPUT_BYTES = 12L * 1024 * 1024
private const val MAX_INPUT_DIMENSION = 16384
private const val MAX_INPUT_PIXELS = 64L * 1024 * 1024
private const val MAX_DECODED_EDGE = 1024

internal fun pinIconStageFile(context: Context, stageId: String): File = File(context.noBackupFilesDir, "pin-icon-$stageId")

/** The provider's grant is used only for this bounded, private copy. */
internal fun stagePinIcon(context: Context, stageId: String, uri: Uri, checkActive: () -> Unit = {}): Boolean {
    if (uri.scheme != "content" || uri.authority.isNullOrBlank() || '@' in uri.authority.orEmpty()) return false
    val atomic = AtomicFile(pinIconStageFile(context, stageId))
    var output: java.io.FileOutputStream? = null
    return try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            output = atomic.startWrite()
            val buffer = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                checkActive()
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0) throw IOException("Image provider returned no data")
                total += count
                if (total > MAX_INPUT_BYTES) throw IOException("Image exceeds size limit")
                output!!.write(buffer, 0, count)
            }
            if (total == 0L) throw IOException("Empty image")
            atomic.finishWrite(output)
            output = null
            true
        } ?: false
    } catch (e: CancellationException) {
        output?.let(atomic::failWrite)
        throw e
    } catch (_: IOException) {
        output?.let(atomic::failWrite)
        false
    } catch (_: SecurityException) {
        output?.let(atomic::failWrite)
        false
    } catch (_: IllegalArgumentException) {
        output?.let(atomic::failWrite)
        false
    }
}

internal fun deletePinIconStage(context: Context, stageId: String) = AtomicFile(pinIconStageFile(context, stageId)).delete()

internal fun cleanupPinIconStages(context: Context, keep: String?) {
    val keepName = keep?.let { "pin-icon-$it" }
    context.noBackupFilesDir.listFiles().orEmpty().forEach { file ->
        if (file.name.startsWith("pin-icon-") &&
            file.name != keepName && file.name != keepName?.plus(".new") && file.name != keepName?.plus(".bak")) {
            file.delete()
        }
    }
}

/** Decoding is sampled before allocation; EXIF mirroring and rotation are applied to the preview. */
internal fun decodeStagedPinIcon(context: Context, stageId: String): Bitmap? {
    val file = pinIconStageFile(context, stageId)
    if (!file.isFile || file.length() !in 1..MAX_INPUT_BYTES) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth !in 1..MAX_INPUT_DIMENSION || bounds.outHeight !in 1..MAX_INPUT_DIMENSION ||
        bounds.outWidth.toLong() * bounds.outHeight > MAX_INPUT_PIXELS) return null
    var sample = 1
    while ((bounds.outWidth + sample - 1) / sample > MAX_DECODED_EDGE ||
        (bounds.outHeight + sample - 1) / sample > MAX_DECODED_EDGE) sample *= 2
    val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
        inSampleSize = sample
        inScaled = false
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }) ?: return null
    if (bitmap.width > MAX_DECODED_EDGE || bitmap.height > MAX_DECODED_EDGE ||
        bitmap.allocationByteCount > MAX_DECODED_EDGE * MAX_DECODED_EDGE * 4) {
        bitmap.recycle()
        return null
    }
    val orientation = try {
        ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (_: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
        else -> return bitmap
    }
    val oriented = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (oriented !== bitmap) bitmap.recycle()
    return oriented
}

internal fun pinIconCropRect(bitmap: Bitmap, zoom: Float, x: Float, y: Float): Rect {
    val edge = (minOf(bitmap.width, bitmap.height) / zoom.coerceIn(1f, 4f)).roundToInt().coerceAtLeast(1)
    val left = ((bitmap.width - edge) * x.coerceIn(0f, 1f)).roundToInt()
    val top = ((bitmap.height - edge) * y.coerceIn(0f, 1f)).roundToInt()
    return Rect(left, top, left + edge, top + edge)
}

/** Normalize to a small owned PNG; source metadata and URI are never retained. */
internal fun croppedPinIcon(bitmap: Bitmap, zoom: Float, x: Float, y: Float): String? {
    val output = Bitmap.createBitmap(PIN_ICON_IMAGE_EDGE, PIN_ICON_IMAGE_EDGE, Bitmap.Config.ARGB_8888)
    Canvas(output).drawBitmap(bitmap, pinIconCropRect(bitmap, zoom, x, y),
        Rect(0, 0, PIN_ICON_IMAGE_EDGE, PIN_ICON_IMAGE_EDGE), Paint(Paint.FILTER_BITMAP_FLAG))
    val bytes = ByteArrayOutputStream().use { stream ->
        val success = output.compress(Bitmap.CompressFormat.PNG, 100, stream)
        if (success) stream.toByteArray() else null
    }
    output.recycle()
    if (bytes == null || bytes.size > PIN_ICON_MAX_IMAGE_BYTES) return null
    return PinIconOverride.Image(Base64.getEncoder().encodeToString(bytes)).encode()
}
