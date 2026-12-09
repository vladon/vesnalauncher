package dev.vladon.vesna.launcher.platform

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

internal data class ShortcutPackageIdentity(val installTime: Long, val signers: List<String>)

@Suppress("DEPRECATION")
internal fun shortcutPackageIdentity(context: Context, packageName: String): ShortcutPackageIdentity? {
    return try {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = pm.getPackageInfo(packageName, flags)
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        if (signatures.isNullOrEmpty() || signatures.size > 16) return null
        val hashes = signatures.map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }.sorted()
        ShortcutPackageIdentity(info.firstInstallTime, hashes)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** Single-signer rotations may retain the recorded certificate in Android's verified lineage. */
internal fun matchesShortcutIdentity(
    saved: ShortcutPackageIdentity,
    current: ShortcutPackageIdentity,
    lineageContains: (String) -> Boolean,
): Boolean {
    if (saved.installTime != current.installTime || saved.signers.isEmpty() || current.signers.isEmpty()) return false
    return if (saved.signers.size == 1 && current.signers.size == 1) {
        saved.signers == current.signers || lineageContains(saved.signers.single())
    } else saved.signers == current.signers
}

internal fun shortcutIdentityStillMatches(context: Context, packageName: String, saved: ShortcutPackageIdentity): Boolean {
    val current = shortcutPackageIdentity(context, packageName) ?: return false
    return matchesShortcutIdentity(saved, current) { hash ->
        if (Build.VERSION.SDK_INT < 28 || hash.length != 64) false else try {
            val bytes = ByteArray(32) { index -> hash.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
            context.packageManager.hasSigningCertificate(packageName, bytes, PackageManager.CERT_INPUT_SHA256)
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
