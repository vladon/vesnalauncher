package dev.vladon.vesna.launcher.settings

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat

internal object AutoThemeLocation {
    private var instance: AutoLocationController? = null

    fun controller(context: Context): AutoLocationController = instance ?: AutoLocationController(
        AndroidAutoLocationProvider(context.applicationContext), SystemClock::elapsedRealtime,
    ).also { instance = it }

    internal fun installForTest(controller: AutoLocationController?) { instance = controller }
}

private class AndroidAutoLocationProvider(private val context: Context) : AutoLocationProvider {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var receiver: BroadcastReceiver? = null
    private var listener: LocationListener? = null
    private var timeout: Runnable? = null
    private var result: ((AutoLocationFix?) -> Unit)? = null

    override fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(
        context, Manifest.permission.ACCESS_COARSE_LOCATION,
    ) == PackageManager.PERMISSION_GRANTED

    override fun isLocationEnabled(): Boolean = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        manager.isLocationEnabled
    } else {
        manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) || manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
    }

    @SuppressLint("MissingPermission")
    override fun lastKnown(): AutoLocationFix? {
        if (!hasPermission()) return null
        var newest: AutoLocationFix? = null
        for (name in listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
            val location = try {
                manager.getLastKnownLocation(name)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            val fix = location?.toFix() ?: continue
            if (!fix.latitude.isFinite() || fix.latitude !in -90.0..90.0 ||
                !fix.longitude.isFinite() || fix.longitude !in -180.0..180.0 || fix.elapsedMillis <= 0
            ) continue
            if (newest == null || fix.elapsedMillis > newest.elapsedMillis) newest = fix
        }
        return newest
    }

    override fun watch(onChanged: () -> Unit) {
        val observer = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) = onChanged()
        }
        val filter = IntentFilter().apply {
            addAction(LocationManager.MODE_CHANGED_ACTION)
            addAction(LocationManager.PROVIDERS_CHANGED_ACTION)
        }
        ContextCompat.registerReceiver(context, observer, filter, ContextCompat.RECEIVER_EXPORTED)
        receiver = observer
    }

    override fun unwatch() {
        receiver?.let(context::unregisterReceiver)
        receiver = null
    }

    @SuppressLint("MissingPermission")
    override fun request(onResult: (AutoLocationFix?) -> Unit): Boolean {
        if (!hasPermission()) return false
        return try {
            if (!manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return false
            result = onResult
            val observer = object : LocationListener {
                override fun onLocationChanged(location: Location) = finish(location.toFix())
                @Deprecated("Deprecated in Android")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = finish(null)
            }
            listener = observer
            manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0L, 0f, observer, Looper.getMainLooper())
            timeout = Runnable { finish(null) }.also { handler.postDelayed(it, 30_000L) }
            true
        } catch (_: SecurityException) {
            cancel()
            false
        } catch (_: IllegalArgumentException) {
            cancel()
            false
        }
    }

    override fun cancel() {
        timeout?.let(handler::removeCallbacks)
        timeout = null
        listener?.let {
            try {
                manager.removeUpdates(it)
            } catch (_: SecurityException) {
                // Permission may have been revoked after registration.
            }
        }
        listener = null
        result = null
    }

    private fun finish(fix: AutoLocationFix?) {
        val callback = result ?: return
        cancel()
        callback(fix)
    }

    private fun Location.toFix() = AutoLocationFix(latitude, longitude, elapsedRealtimeNanos / 1_000_000L)
}
