package io.github.dadevmikey.ringmote.actions

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import io.github.dadevmikey.ringmote.ble.bluetoothAdapter
import io.github.dadevmikey.ringmote.data.PresenterKey
import java.util.concurrent.Executor

@RequiresApi(28)
@SuppressLint("MissingPermission")
class HidPresenterHandler(
    private val context: Context,
    private val onState: (registered: Boolean, hostName: String?, message: String?) -> Unit
) {
    private val adapter = context.bluetoothAdapter()
    private val main = Handler(Looper.getMainLooper())
    private var profile: BluetoothHidDevice? = null
    private var host: BluetoothDevice? = null
    private var registered = false
    private var closed = false
    private var leds: Byte = 0
    private val registrationTimeout = Runnable {
        if (!registered) report("Bluetooth keyboard registration timed out. Restart the session to retry.")
    }

    fun start() {
        val requested = runCatching { adapter?.getProfileProxy(context, listener, BluetoothProfile.HID_DEVICE) == true }
            .getOrDefault(false)
        if (!requested) report("Bluetooth keyboard mode is unavailable on this phone.")
        else main.postDelayed(registrationTimeout, 12_000)
    }

    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profileId: Int, proxy: BluetoothProfile) {
            main.post {
                val hid = proxy as? BluetoothHidDevice ?: return@post
                if (closed) {
                    runCatching { adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid) }
                    return@post
                }
                profile = hid
                val sdp = BluetoothHidDeviceAppSdpSettings(
                    "RingMote", "Presentation keyboard", "RingMote",
                    BluetoothHidDevice.SUBCLASS1_KEYBOARD, keyboardDescriptor()
                )
                val accepted = runCatching {
                    hid.registerApp(sdp, null, null, Executor { main.post(it) }, callback)
                }.getOrDefault(false)
                if (!accepted) {
                    main.removeCallbacks(registrationTimeout)
                    report("Android could not register the Bluetooth keyboard.")
                }
            }
        }

        override fun onServiceDisconnected(profileId: Int) {
            main.post {
                profile = null
                host = null
                registered = false
                report("The Bluetooth keyboard profile disconnected.")
            }
        }
    }

    private val callback by lazy {
        object : BluetoothHidDevice.Callback() {
            override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, isRegistered: Boolean) {
                if (closed) return
                main.removeCallbacks(registrationTimeout)
                registered = isRegistered
                if (!isRegistered) host = null
                if (isRegistered && pluggedDevice != null &&
                    runCatching { profile?.getConnectionState(pluggedDevice) }.getOrNull() == BluetoothProfile.STATE_CONNECTED
                ) host = pluggedDevice
                report(if (isRegistered) null else "Android released the keyboard. Restart the session to register again.")
            }

            override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
                if (closed) return
                when (state) {
                    BluetoothProfile.STATE_CONNECTED -> host = device
                    BluetoothProfile.STATE_DISCONNECTED -> if (host == device) host = null
                }
                report(null)
            }

            override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
                val report = when (type) {
                    BluetoothHidDevice.REPORT_TYPE_INPUT -> ByteArray(8)
                    BluetoothHidDevice.REPORT_TYPE_OUTPUT -> byteArrayOf(leds)
                    else -> null
                }
                runCatching {
                    if (report != null && id == 0.toByte()) {
                        val count = if (bufferSize > 0) minOf(bufferSize, report.size) else report.size
                        profile?.replyReport(device, type, id, report.copyOf(count))
                    } else profile?.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
                }
            }

            override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
                val valid = type == BluetoothHidDevice.REPORT_TYPE_OUTPUT && id == 0.toByte() && data.isNotEmpty()
                if (valid) leds = data[0]
                runCatching {
                    profile?.reportError(device, if (valid) BluetoothHidDevice.ERROR_RSP_SUCCESS
                        else BluetoothHidDevice.ERROR_RSP_INVALID_PARAM)
                }
            }

            override fun onInterruptData(device: BluetoothDevice, reportId: Byte, data: ByteArray) {
                if (reportId == 0.toByte() && data.isNotEmpty()) leds = data[0]
            }

            override fun onVirtualCableUnplug(device: BluetoothDevice) {
                if (host == device) {
                    host = null
                    report(null)
                }
            }
        }
    }

    fun connect(address: String): Boolean = runCatching {
        if (!registered) return false
        val device = adapter?.getRemoteDevice(address) ?: return false
        device.bondState == BluetoothDevice.BOND_BONDED && profile?.connect(device) == true
    }.getOrDefault(false)

    fun send(key: PresenterKey): Boolean = runCatching {
        val device = host ?: return false
        val hid = profile ?: return false
        val down = ByteArray(8).apply { this[2] = key.usage }
        val pressed = hid.sendReport(device, 0, down)
        val released = hid.sendReport(device, 0, ByteArray(8))
        pressed && released
    }.getOrDefault(false)

    private fun report(message: String?) {
        if (closed) return
        val label = host?.let { runCatching { it.name }.getOrNull() ?: "Bluetooth host" }
        onState(registered, label, message)
    }

    fun close() {
        closed = true
        main.removeCallbacks(registrationTimeout)
        val hid = profile
        if (hid != null) {
            runCatching { hid.unregisterApp() }
            runCatching { adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid) }
        }
        profile = null
        host = null
        registered = false
    }

    private fun keyboardDescriptor() = intArrayOf(
        0x05, 0x01, 0x09, 0x06, 0xa1, 0x01,
        0x05, 0x07, 0x19, 0xe0, 0x29, 0xe7, 0x15, 0x00, 0x25, 0x01,
        0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
        0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
        0x95, 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x91, 0x02,
        0x95, 0x01, 0x75, 0x03, 0x91, 0x01,
        0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65,
        0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00, 0xc0
    ).map(Int::toByte).toByteArray()
}
