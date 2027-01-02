package dev.vladon.vesna.launcher.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build

internal data class FeedCardConditions(
    val wifiConnected: Boolean = false,
    val bluetoothConnected: Boolean = false,
) {
    val isEmpty: Boolean get() = !wifiConnected && !bluetoothConnected

    fun matches(state: FeedCardConnectionState): Boolean =
        (!wifiConnected || state.wifiConnected == true) &&
            (!bluetoothConnected || state.bluetoothConnected == true)
}

internal data class FeedCardConnectionState(
    val wifiConnected: Boolean? = null,
    val bluetoothConnected: Boolean? = null,
    val bluetoothPermissionGranted: Boolean = false,
)

internal fun currentFeedCardConnectionState(context: Context, needed: FeedCardConditions): FeedCardConnectionState {
    val bluetoothPermissionGranted = hasBluetoothConnectionPermission(context)
    return FeedCardConnectionState(
        wifiConnected = if (needed.wifiConnected) connectedWifi(context) else null,
        bluetoothConnected = if (needed.bluetoothConnected && bluetoothPermissionGranted) connectedBluetooth(context) else null,
        bluetoothPermissionGranted = bluetoothPermissionGranted,
    )
}

internal fun hasBluetoothConnectionPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

private fun connectedWifi(context: Context): Boolean? {
    return try {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return null
        manager.allNetworks.any { manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
    } catch (_: SecurityException) {
        null
    }
}

@SuppressLint("MissingPermission")
private fun connectedBluetooth(context: Context): Boolean? {
    return try {
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        val profiles = buildList {
            add(BluetoothProfile.HEADSET)
            add(BluetoothProfile.A2DP)
            add(BluetoothProfile.GATT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) add(BluetoothProfile.HEARING_AID)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(BluetoothProfile.LE_AUDIO)
        }
        // Read profile connection state only; never scan or enumerate paired devices.
        profiles.any { adapter.getProfileConnectionState(it) == BluetoothAdapter.STATE_CONNECTED }
    } catch (_: SecurityException) {
        null
    }
}
