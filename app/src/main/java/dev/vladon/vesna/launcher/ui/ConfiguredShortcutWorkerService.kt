package dev.vladon.vesna.launcher.ui

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.os.RemoteException
import dev.vladon.vesna.launcher.apps.AppKey
import dev.vladon.vesna.launcher.platform.LegacyShortcut
import dev.vladon.vesna.launcher.platform.ShortcutPackageIdentity
import dev.vladon.vesna.launcher.workspace.Container
import dev.vladon.vesna.launcher.workspace.WorkspaceItem
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

/** Parses publisher-owned parcelables outside the launcher process. */
internal class ConfiguredShortcutWorkerService : Service() {
    private val messenger = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.what != DECODE || message.sendingUid != Process.myUid()) return@Handler true
        val reply = message.replyTo ?: return@Handler true
        val response = Bundle()
        try {
            var unsupportedCrossProfileLegacy = false
            val decoded = run {
                val input = message.data
                val packageName = input.getString("package") ?: return@run null
                val className = input.getString("class") ?: return@run null
                @Suppress("DEPRECATION")
                val data = input.getParcelable<Intent>("result") ?: return@run null
                val source = AppKey(packageName, className, input.getLong("user"))
                configuredShortcutResult(applicationContext, source, data, onUnsupportedCrossProfileLegacy = {
                    unsupportedCrossProfileLegacy = true
                })
            }
            if (unsupportedCrossProfileLegacy) {
                response.putInt("type", CROSS_PROFILE_LEGACY)
            } else if (decoded?.request != null) {
                val id = decoded.item.key.shortcutId
                val label = decoded.item.shortcutLabel
                if (id != null && id.length <= 2048 && label != null && label.length <= 1024) {
                    response.putInt("type", MODERN)
                    response.putString("id", id)
                    response.putString("label", label)
                    response.putParcelable("request", decoded.request)
                }
            } else if (decoded?.legacy != null) {
                val legacy = decoded.legacy
                response.putInt("type", LEGACY)
                response.putString("id", decoded.item.key.legacyId)
                response.putString("label", legacy.label)
                response.putString("intent", legacy.intentUri)
                response.putString("icon", legacy.icon)
                response.putString("recipient", legacy.recipient.flattenToString())
                response.putLong("sourceTime", legacy.sourceIdentity.installTime)
                response.putStringArrayList("sourceSigners", ArrayList(legacy.sourceIdentity.signers))
                response.putLong("recipientTime", legacy.recipientIdentity.installTime)
                response.putStringArrayList("recipientSigners", ArrayList(legacy.recipientIdentity.signers))
            }
        } catch (_: RuntimeException) {
            response.clear()
        }
        response.putBoolean("workerGraphInitialized", (application as? dev.vladon.vesna.launcher.VesnaApplication)?.hasLauncherGraph() != false)
        response.putInt("workerPid", Process.myPid())
        try {
            reply.send(Message.obtain(null, DECODE).apply { data = response })
        } catch (_: RemoteException) {
            // The requesting Home process is gone.
        } catch (_: IllegalArgumentException) {
            // The reply could not be delivered.
        } catch (_: SecurityException) {
            // The reply could not be delivered.
        }
        true
    })

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    companion object {
        const val DECODE = 1
        const val MODERN = 1
        const val LEGACY = 2
        const val CROSS_PROFILE_LEGACY = 3
    }
}

internal sealed interface ConfiguredShortcutWorkerResult {
    data class Success(val value: ConfiguredShortcutResult) : ConfiguredShortcutWorkerResult
    data object UnsupportedCrossProfileLegacy : ConfiguredShortcutWorkerResult
}

/** Called only on the bounded worker thread; its wait can outlive the UI timeout. */
internal fun decodeConfiguredShortcutInWorker(context: Context, source: AppKey, data: Intent): ConfiguredShortcutWorkerResult? {
    val connected = CountDownLatch(1)
    val completed = CountDownLatch(1)
    val service = AtomicReference<Messenger?>()
    val response = AtomicReference<Bundle?>()
    val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.what == ConfiguredShortcutWorkerService.DECODE && message.sendingUid == Process.myUid()) {
            response.set(message.data)
            completed.countDown()
        }
        true
    })
    val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service.set(Messenger(binder))
            connected.countDown()
        }
        override fun onServiceDisconnected(name: ComponentName) { connected.countDown(); completed.countDown() }
        override fun onBindingDied(name: ComponentName) { connected.countDown(); completed.countDown() }
        override fun onNullBinding(name: ComponentName) { connected.countDown(); completed.countDown() }
    }
    val app = context.applicationContext
    if (!app.bindService(Intent(app, ConfiguredShortcutWorkerService::class.java), connection, Context.BIND_AUTO_CREATE)) return null
    return try {
        connected.await()
        val target = service.get() ?: return null
        val request = Message.obtain(null, ConfiguredShortcutWorkerService.DECODE).apply {
            replyTo = reply
            this.data = Bundle().apply {
                putString("package", source.packageName)
                putString("class", source.className)
                putLong("user", source.userSerial)
                putParcelable("result", data)
            }
        }
        target.send(request)
        completed.await()
        val result = response.get() ?: return null
        val workerPid = result.getInt("workerPid")
        if (workerPid <= 0 || workerPid == Process.myPid()) return null
        if (!result.containsKey("workerGraphInitialized") || result.getBoolean("workerGraphInitialized", true)) return null
        when (result.getInt("type")) {
            ConfiguredShortcutWorkerService.MODERN -> {
                val id = result.getString("id") ?: return null
                val label = result.getString("label") ?: return null
                @Suppress("DEPRECATION")
                val pin = result.getParcelable<LauncherApps.PinItemRequest>("request") ?: return null
                ConfiguredShortcutWorkerResult.Success(ConfiguredShortcutResult(WorkspaceItem(0, source.copy(shortcutId = id), Container.WORKSPACE, 0, shortcutLabel = label), request = pin))
            }
            ConfiguredShortcutWorkerService.LEGACY -> {
                val id = result.getString("id") ?: return null
                val label = result.getString("label") ?: return null
                val uri = result.getString("intent") ?: return null
                val recipient = result.getString("recipient")?.let(ComponentName::unflattenFromString) ?: return null
                val sourceSigners = result.getStringArrayList("sourceSigners") ?: return null
                val recipientSigners = result.getStringArrayList("recipientSigners") ?: return null
                val legacy = LegacyShortcut(label, uri, result.getString("icon"), recipient,
                    ShortcutPackageIdentity(result.getLong("sourceTime"), sourceSigners),
                    ShortcutPackageIdentity(result.getLong("recipientTime"), recipientSigners))
                ConfiguredShortcutWorkerResult.Success(ConfiguredShortcutResult(WorkspaceItem(0, source.copy(legacyId = id), Container.WORKSPACE, 0), legacy = legacy))
            }
            ConfiguredShortcutWorkerService.CROSS_PROFILE_LEGACY -> ConfiguredShortcutWorkerResult.UnsupportedCrossProfileLegacy
            else -> null
        }
    } catch (_: RemoteException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalStateException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        null
    } finally {
        try {
            app.unbindService(connection)
        } catch (_: IllegalArgumentException) {
            // The service may already be disconnected.
        }
    }
}
