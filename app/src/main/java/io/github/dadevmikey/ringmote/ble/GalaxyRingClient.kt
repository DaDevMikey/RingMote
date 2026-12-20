package io.github.dadevmikey.ringmote.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.util.UUID

/** A secondary client on Android's existing bond. All state is confined to the main looper. */
@SuppressLint("MissingPermission")
class GalaxyRingClient(
    private val context: Context,
    private val onReady: () -> Unit,
    private val onPinch: (Long) -> Unit,
    private val onBattery: (RingBattery) -> Unit,
    private val onClosed: (String?) -> Unit
) {
    private enum class Phase { SETUP, ENABLING, READY, STOPPING, CLOSED }
    private enum class Write { ENABLE, DISABLE, BATTERY }

    private val handler = Handler(Looper.getMainLooper())
    private var phase = Phase.SETUP
    private var gatt: BluetoothGatt? = null
    private var receive: BluetoothGattCharacteristic? = null
    private var transmit: BluetoothGattCharacteristic? = null
    private var standardBattery: BluetoothGattCharacteristic? = null
    private var batteryReadPending = false
    private var initialBatteryRetry = true
    private var enableSent = false
    private var pendingWrite: Write? = null
    private var disableSent = false
    private var closeReason: String? = null
    private var lastSequence: Byte? = null
    private var lastPinchAt = 0L
    private val setupTimeout = Runnable { stop("The ring did not complete setup in time.") }
    private val batteryPoll = Runnable { gatt?.let(::pollBattery) }

    fun connect(address: String) {
        try {
            val adapter = context.bluetoothAdapter()?.takeIf { it.isEnabled }
            val device = adapter?.getRemoteDevice(address)
            if (device?.bondState != BluetoothDevice.BOND_BONDED) {
                close("Turn on Bluetooth and pair the selected ring in Galaxy Wearable.")
                return
            }
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            if (gatt == null) close("Could not start the ring connection.")
            else handler.postDelayed(setupTimeout, 18_000)
        } catch (_: IllegalArgumentException) {
            close("Select your ring again.")
        } catch (_: SecurityException) {
            close("Bluetooth permission is required.")
        }
    }

    private fun dispatch(connection: BluetoothGatt, action: () -> Unit) {
        handler.post {
            if (gatt !== connection || phase == Phase.CLOSED) return@post
            try {
                action()
            } catch (_: SecurityException) {
                close("Bluetooth permission was revoked.")
            }
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(connection: BluetoothGatt, status: Int, newState: Int) =
            dispatch(connection) {
                when {
                    newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS ->
                        close(if (phase == Phase.STOPPING) closeReason else "Ring disconnected (Bluetooth status $status).")
                    newState == BluetoothProfile.STATE_CONNECTED && phase == Phase.SETUP -> {
                        if (!connection.discoverServices()) close("Could not discover the ring's services.")
                    }
                }
            }

        override fun onServicesDiscovered(connection: BluetoothGatt, status: Int) = dispatch(connection) {
            if (phase != Phase.SETUP) return@dispatch
            val pipes = connection.services.filter { it.uuid == GestureProtocol.service }.mapNotNull { service ->
                val rx = service.getCharacteristic(GestureProtocol.receive)
                val tx = service.getCharacteristic(GestureProtocol.transmit)
                if (rx != null && tx != null &&
                    rx.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 &&
                    tx.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
                ) rx to tx else null
            }
            val pipe = pipes.singleOrNull()
            val descriptor = pipe?.first?.getDescriptor(GestureProtocol.configuration)
            if (status != BluetoothGatt.GATT_SUCCESS || pipe == null || descriptor == null) {
                close("The ring did not expose a compatible gesture service.")
                return@dispatch
            }
            receive = pipe.first
            transmit = pipe.second
            standardBattery = connection.getService(BATTERY_SERVICE)?.getCharacteristic(BATTERY_LEVEL)
                ?.takeIf { it.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0 }
            if (!connection.setCharacteristicNotification(pipe.first, true) ||
                !subscribe(connection, descriptor)
            ) close("Could not subscribe to ring gestures.")
        }

        override fun onDescriptorWrite(connection: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) =
            dispatch(connection) {
                if (phase != Phase.SETUP || descriptor.characteristic !== receive ||
                    descriptor.uuid != GestureProtocol.configuration
                ) return@dispatch
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    close("The ring refused the gesture subscription (status $status).")
                    return@dispatch
                }
                connection.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_LOW_POWER)
                phase = Phase.ENABLING
                enableSent = write(connection, Write.ENABLE)
                if (!enableSent) close("Could not request gesture detection.")
            }

        override fun onCharacteristicWrite(
            connection: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) = dispatch(connection) {
            if (characteristic !== transmit) return@dispatch
            val completed = pendingWrite ?: return@dispatch
            pendingWrite = null
            when {
                phase == Phase.STOPPING -> if (!disableSent) sendDisable()
                completed == Write.ENABLE && status != BluetoothGatt.GATT_SUCCESS ->
                    stop("The ring gesture command failed (status $status).")
                completed == Write.ENABLE && phase == Phase.READY -> scheduleBatteryPoll(1_500)
            }
        }

        override fun onCharacteristicRead(
            connection: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) = handleBatteryRead(connection, characteristic, value.copyOf(), status)

        @Deprecated("Required for API 26–32")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(
            connection: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) = handleBatteryRead(connection, characteristic, characteristic.value?.copyOf(), status)

        override fun onCharacteristicChanged(
            connection: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray
        ) = receiveFrame(connection, characteristic, value.copyOf())

        @Deprecated("Required for API 26–32")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(connection: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            val value = characteristic.value?.copyOf() ?: return
            receiveFrame(connection, characteristic, value)
        }
    }

    private fun receiveFrame(connection: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
        val receivedAt = SystemClock.elapsedRealtime()
        dispatch(connection) {
            if (characteristic !== receive) return@dispatch
            if (phase == Phase.READY) GestureProtocol.batteryStatus(value)?.let(::publishBattery)
            when (GestureProtocol.decode(value)) {
                GestureProtocol.Message.ENABLED -> if (phase == Phase.ENABLING) {
                    handler.removeCallbacks(setupTimeout)
                    phase = Phase.READY
                    onReady()
                    if (pendingWrite == null) scheduleBatteryPoll(1_500)
                }
                GestureProtocol.Message.DISABLED -> {
                    close(if (phase == Phase.STOPPING) closeReason else "Gesture detection was turned off by the ring or another app.")
                }
                GestureProtocol.Message.REJECTED -> if (phase == Phase.ENABLING) {
                    close("The ring declined to enable gestures.")
                }
                GestureProtocol.Message.PINCH -> if (phase == Phase.READY) {
                    val sequence = value.getOrNull(3)
                    if (sequence == null || sequence != lastSequence || receivedAt - lastPinchAt > 250) {
                        lastSequence = sequence
                        lastPinchAt = receivedAt
                        onPinch(receivedAt)
                    }
                }
                GestureProtocol.Message.OTHER -> Unit
            }
        }
    }

    fun stop(reason: String? = null) {
        if (phase == Phase.CLOSED || phase == Phase.STOPPING) return
        phase = Phase.STOPPING
        handler.removeCallbacks(batteryPoll)
        closeReason = reason
        if (!enableSent) {
            close(reason)
            return
        }
        handler.postDelayed({
            close(listOfNotNull(reason, "The ring did not confirm gesture disable.").joinToString(" "))
        }, 1_500)
        if (pendingWrite == null && !batteryReadPending) sendDisable()
    }

    private fun sendDisable() {
        val connection = gatt ?: return
        disableSent = runCatching { write(connection, Write.DISABLE) }.getOrDefault(false)
        if (!disableSent) close("Could not turn off gesture detection on the ring.")
    }

    private fun handleBatteryRead(
        connection: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray?,
        status: Int
    ) = dispatch(connection) {
        if (characteristic !== standardBattery || !batteryReadPending) return@dispatch
        batteryReadPending = false
        if (phase == Phase.STOPPING) {
            sendDisable()
            return@dispatch
        }
        val percentage = value?.singleOrNull()?.toInt()?.and(0xff)?.takeIf { it <= 100 }
        if (status == BluetoothGatt.GATT_SUCCESS && percentage != null) {
            publishBattery(RingBattery(percentage, null))
        } else {
            standardBattery = null
            pollBattery(connection)
        }
    }

    private fun pollBattery(connection: BluetoothGatt) {
        if (phase != Phase.READY) return
        if (pendingWrite == null && !batteryReadPending) {
            batteryReadPending = standardBattery?.let { characteristic ->
                runCatching { connection.readCharacteristic(characteristic) }.getOrDefault(false)
            } == true
            if (!batteryReadPending) runCatching { write(connection, Write.BATTERY) }
        }
        val interval = if (initialBatteryRetry) 5_000L else BATTERY_REFRESH_INTERVAL_MS
        initialBatteryRetry = false
        scheduleBatteryPoll(interval)
    }

    private fun publishBattery(battery: RingBattery) {
        onBattery(battery)
        initialBatteryRetry = false
        scheduleBatteryPoll(BATTERY_REFRESH_INTERVAL_MS)
    }

    private fun scheduleBatteryPoll(delayMs: Long) {
        handler.removeCallbacks(batteryPoll)
        handler.postDelayed(batteryPoll, delayMs)
    }

    @Suppress("DEPRECATION")
    private fun subscribe(connection: BluetoothGatt, descriptor: BluetoothGattDescriptor): Boolean =
        if (Build.VERSION.SDK_INT >= 33) {
            connection.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) ==
                BluetoothStatusCodes.SUCCESS
        } else {
            descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            connection.writeDescriptor(descriptor)
        }

    @Suppress("DEPRECATION")
    private fun write(connection: BluetoothGatt, command: Write): Boolean {
        val characteristic = transmit ?: return false
        val bytes = when (command) {
            Write.ENABLE -> GestureProtocol.command(true)
            Write.DISABLE -> GestureProtocol.command(false)
            Write.BATTERY -> GestureProtocol.batteryRequest()
        }
        val type = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val accepted = if (Build.VERSION.SDK_INT >= 33) {
            connection.writeCharacteristic(characteristic, bytes, type) == BluetoothStatusCodes.SUCCESS
        } else {
            characteristic.writeType = type
            characteristic.value = bytes
            connection.writeCharacteristic(characteristic)
        }
        if (accepted) pendingWrite = command
        return accepted
    }

    private fun close(reason: String?) {
        if (phase == Phase.CLOSED) return
        release()
        onClosed(reason)
    }

    fun release() {
        phase = Phase.CLOSED
        handler.removeCallbacksAndMessages(null)
        val connection = gatt
        gatt = null
        runCatching { connection?.disconnect() }
        runCatching { connection?.close() }
    }

    private companion object {
        const val BATTERY_REFRESH_INTERVAL_MS = 10 * 60_000L
        val BATTERY_SERVICE = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
    }
}
