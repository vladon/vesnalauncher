package dev.vladon.vesna.launcher.data

import android.content.SharedPreferences
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** App gesture targets stay in preferences excluded from device backup. */
class GestureTargetStore(
    private val protectedPrefs: SharedPreferences,
    private val personal: (Long) -> Boolean,
) {
    fun isPersonal(serial: Long): Boolean = serial >= 0 && personal(serial)

    fun protect(encoded: String): String? {
        val token = TOKEN_PREFIX + UUID.randomUUID().toString()
        if (protectedPrefs.edit().putString(token, encoded).commit()) return token
        protectedPrefs.edit().remove(token).apply()
        return null
    }

    fun resolve(token: String): String? {
        if (!token.startsWith(TOKEN_PREFIX)) return null
        return try {
            protectedPrefs.getString(token, null)
        } catch (_: ClassCastException) {
            null
        }
    }

    internal fun fingerprint(value: String): String? = synchronized(fingerprintLock) {
        val encoded = try {
            if (protectedPrefs.contains(FINGERPRINT_KEY)) {
                protectedPrefs.getString(FINGERPRINT_KEY, null) ?: return@synchronized null
            } else {
                val generated = ByteArray(32)
                SecureRandom().nextBytes(generated)
                Base64.getEncoder().encodeToString(generated)
            }
        } catch (_: ClassCastException) {
            return@synchronized null
        }
        val key = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            return@synchronized null
        }
        if (key.size != 32 || Base64.getEncoder().encodeToString(key) != encoded) {
            return@synchronized null
        }
        if (durableFingerprintKeys[protectedPrefs] != encoded) {
            if (!protectedPrefs.edit()
                    .putString(FINGERPRINT_KEY, encoded)
                    .putString(FINGERPRINT_COMMIT_MARKER, UUID.randomUUID().toString())
                    .commit()
            ) {
                return@synchronized null
            }
            durableFingerprintKeys[protectedPrefs] = encoded
        }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        mac.doFinal(value.toByteArray(Charsets.UTF_8)).joinToString("") {
            "%02x".format(it.toInt() and 0xff)
        }
    }

    companion object {
        const val TOKEN_PREFIX = "layout:work:"
        private const val FINGERPRINT_KEY = "gesture-state-fingerprint-key"
        private const val FINGERPRINT_COMMIT_MARKER = "gesture-state-fingerprint-marker"
        private val fingerprintLock = Any()
        private val durableFingerprintKeys = java.util.WeakHashMap<SharedPreferences, String>()
    }
}
