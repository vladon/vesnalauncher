package dev.vladon.vesna.launcher.data

import android.graphics.BitmapFactory
import java.util.Base64
import org.json.JSONException
import org.json.JSONObject

internal const val PIN_ICON_IMAGE_EDGE = 96
internal const val PIN_ICON_MAX_IMAGE_BYTES = 48 * 1024
internal const val PIN_ICON_MAX_TOTAL_CHARS = 768 * 1024
private const val MAX_ICON_SPEC_CHARS = (PIN_ICON_MAX_IMAGE_BYTES + 2) / 3 * 4 + 512

internal val BUILT_IN_ICON_NAMES = listOf("mail", "calculator", "clock", "contacts", "downloads", "email", "phone", "settings", "messages", "chat")

/** A portable choice: no URI, local path, profile identifier or private shortcut intent. */
internal sealed interface PinIconOverride {
    data class BuiltIn(val name: String) : PinIconOverride
    data class App(val packageName: String, val className: String) : PinIconOverride
    data class Pack(val packageName: String, val drawableName: String) : PinIconOverride
    data class Image(val base64: String) : PinIconOverride
}

internal fun PinIconOverride.encode(): String = when (this) {
    is PinIconOverride.BuiltIn -> JSONObject().put("type", "builtin").put("name", name)
    is PinIconOverride.App -> JSONObject().put("type", "app").put("package", packageName).put("class", className)
    is PinIconOverride.Pack -> JSONObject().put("type", "pack").put("package", packageName).put("name", drawableName)
    is PinIconOverride.Image -> JSONObject().put("type", "image").put("data", base64)
}.toString()

private fun packageNameIsValid(name: String): Boolean = name.length in 1..255 &&
    name.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+"))

/** Validate imported/saved data before any mutation; only bounded, normalized PNGs are accepted. */
internal fun parsePinIconOverride(encoded: String): PinIconOverride? {
    if (encoded.length > MAX_ICON_SPEC_CHARS) return null
    return try {
        val json = JSONObject(encoded)
        fun text(key: String): String? = json.opt(key) as? String
        when (text("type")) {
            "builtin" -> text("name")?.takeIf { json.length() == 2 && it in BUILT_IN_ICON_NAMES }?.let(PinIconOverride::BuiltIn)
            "app" -> {
                val pkg = text("package") ?: return null
                val cls = text("class") ?: return null
                if (json.length() != 3 || !packageNameIsValid(pkg) || cls.length !in 1..255 ||
                    !cls.matches(Regex("[A-Za-z0-9_.$]+"))) null else PinIconOverride.App(pkg, cls)
            }
            "pack" -> {
                val pkg = text("package") ?: return null
                val name = text("name") ?: return null
                if (json.length() != 3 || !packageNameIsValid(pkg) || name.length !in 1..255 ||
                    !name.matches(Regex("[a-z][a-z0-9_]*"))) null else PinIconOverride.Pack(pkg, name)
            }
            "image" -> {
                val data = text("data") ?: return null
                if (json.length() != 2) return null
                val bytes = Base64.getDecoder().decode(data)
                if (bytes.size !in 1..PIN_ICON_MAX_IMAGE_BYTES || Base64.getEncoder().encodeToString(bytes) != data ||
                    bytes.size < 8 || !bytes.copyOfRange(0, 8).contentEquals(byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10))) return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth != PIN_ICON_IMAGE_EDGE || bounds.outHeight != PIN_ICON_IMAGE_EDGE) return null
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                val valid = bitmap.width == PIN_ICON_IMAGE_EDGE && bitmap.height == PIN_ICON_IMAGE_EDGE &&
                    bitmap.allocationByteCount <= PIN_ICON_IMAGE_EDGE * PIN_ICON_IMAGE_EDGE * 4
                bitmap.recycle()
                if (valid) PinIconOverride.Image(data) else null
            }
            else -> null
        }
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}
