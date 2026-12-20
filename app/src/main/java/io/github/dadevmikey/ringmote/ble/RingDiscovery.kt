package io.github.dadevmikey.ringmote.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.dadevmikey.ringmote.data.RingDevice
import kotlinx.coroutines.delay

fun Context.bluetoothAdapter(): BluetoothAdapter? =
    getSystemService(BluetoothManager::class.java)?.adapter

fun Context.hasPermission(permission: String) =
    checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

val ringPermissions: Array<String>
    get() = if (Build.VERSION.SDK_INT >= 31) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else if (Build.VERSION.SDK_INT >= 29) {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    } else {
        arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

@SuppressLint("MissingPermission")
class RingDiscovery(private val context: Context) {
    suspend fun find(onFound: (RingDevice) -> Unit) {
        val adapter = context.bluetoothAdapter()?.takeIf { it.isEnabled }
            ?: error("Turn on Bluetooth to find your ring.")
        adapter.bondedDevices.filter { device ->
            isRingName(device.name) || device.uuids?.any { it.uuid == GestureProtocol.service } == true
        }.forEach {
            onFound(RingDevice(it.name ?: "Galaxy Ring", it.address))
        }
        val scanner = adapter.bluetoothLeScanner ?: error("Bluetooth scanning is unavailable.")
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        var active = true
        var failure: Int? = null
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                main.post {
                    if (!active) return@post
                    runCatching {
                        val device = result.device
                        val name = result.scanRecord?.deviceName ?: device.name
                        val matchesService = result.scanRecord?.serviceUuids
                            ?.any { it.uuid == GestureProtocol.service } == true
                        if (device.bondState == BluetoothDevice.BOND_BONDED &&
                            (matchesService || isRingName(name))
                        ) {
                            onFound(RingDevice(name ?: "Galaxy Ring", device.address))
                        }
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                main.post { if (active) failure = errorCode }
            }
        }
        scanner.startScan(emptyList(), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build(), callback)
        try {
            repeat(16) {
                delay(500)
                failure?.let { error("Bluetooth scan failed (code $it). Check Bluetooth and try again.") }
            }
        } finally {
            active = false
            runCatching { scanner.stopScan(callback) }
        }
    }

    private fun isRingName(name: String?) = name?.let {
        it.startsWith("Galaxy Ring", ignoreCase = true) || it.startsWith("SM-Q5", ignoreCase = true)
    } == true
}
