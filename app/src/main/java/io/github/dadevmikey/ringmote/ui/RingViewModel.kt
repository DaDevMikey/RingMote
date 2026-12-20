package io.github.dadevmikey.ringmote.ui

import android.annotation.SuppressLint
import android.app.Application
import android.content.Intent
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.dadevmikey.ringmote.ble.PinchAction
import io.github.dadevmikey.ringmote.ble.RingDiscovery
import io.github.dadevmikey.ringmote.ble.bluetoothAdapter
import io.github.dadevmikey.ringmote.ble.hasPermission
import io.github.dadevmikey.ringmote.ble.ringPermissions
import io.github.dadevmikey.ringmote.data.RingMoteApp
import io.github.dadevmikey.ringmote.data.RingDevice
import io.github.dadevmikey.ringmote.data.RingSettings
import io.github.dadevmikey.ringmote.service.RingGestureService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DiscoveryState(
    val scanning: Boolean = false,
    val devices: List<RingDevice> = emptyList(),
    val message: String? = null
)

class RingViewModel(private val app: Application) : AndroidViewModel(app) {
    private val store = (app as RingMoteApp).settings
    val settings = store.state
    val session = RingGestureService.state

    private val mutableDiscovery = MutableStateFlow(DiscoveryState())
    val discovery = mutableDiscovery.asStateFlow()
    private val mutableMessage = MutableStateFlow<String?>(null)
    val message = mutableMessage.asStateFlow()
    private val mutableDiscoverableUntil = MutableStateFlow(0L)
    val discoverableUntil = mutableDiscoverableUntil.asStateFlow()
    private var scanJob: Job? = null

    fun update(transform: (RingSettings) -> RingSettings) {
        if (!session.value.active) store.update(transform)
    }

    fun finishSetup(ring: RingDevice? = null) {
        stopScan()
        mutableMessage.value = null
        store.update { it.copy(ring = ring ?: it.ring, onboarded = true) }
    }

    fun scan() {
        if (scanJob?.isActive == true || session.value.active) return
        scanJob = viewModelScope.launch {
            mutableDiscovery.value = DiscoveryState(scanning = true)
            try {
                RingDiscovery(app).find { device ->
                    val devices = mutableDiscovery.value.devices
                    mutableDiscovery.value = mutableDiscovery.value.copy(
                        devices = (devices.filterNot { it.address == device.address } + device)
                            .sortedWith(compareBy(RingDevice::name, RingDevice::address))
                    )
                }
                if (mutableDiscovery.value.devices.isEmpty()) {
                    mutableDiscovery.value = mutableDiscovery.value.copy(
                        message = "Pair your Galaxy Ring in Galaxy Wearable, then scan again."
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IllegalStateException) {
                mutableDiscovery.value = mutableDiscovery.value.copy(message = failure.message)
            } catch (_: RuntimeException) {
                mutableDiscovery.value = mutableDiscovery.value.copy(message = "Could not scan. Check Bluetooth permissions and try again.")
            } finally {
                mutableDiscovery.value = mutableDiscovery.value.copy(scanning = false)
            }
        }
    }

    fun stopScan() {
        scanJob?.cancel()
    }

    fun setListening(enabled: Boolean, training: Boolean = false) {
        mutableMessage.value = null
        val action = when {
            !enabled -> RingGestureService.STOP
            training -> RingGestureService.START_TRAINING
            else -> RingGestureService.START
        }
        val command = RingGestureService.command(app, action)
        try {
            if (enabled) {
                if (!ringPermissions.all(app::hasPermission)) {
                    showMessage("Allow Bluetooth access before starting.")
                    return
                }
                mutableDiscoverableUntil.value = 0L
                app.startForegroundService(command)
            } else app.startService(command)
        } catch (_: RuntimeException) {
            showMessage("Android did not allow the session change. Open RingMote and try again.")
        }
    }

    fun startPractice(goal: PinchAction) {
        val command = RingGestureService.command(app, RingGestureService.PRACTICE_ATTEMPT)
            .putExtra(RingGestureService.PRACTICE_TWO, goal == PinchAction.DOUBLE)
        runCatching { app.startService(command) }
            .onFailure { showMessage("Could not start the practice attempt.") }
    }

    @SuppressLint("MissingPermission")
    fun pairedHosts(): List<RingDevice> = runCatching {
        app.bluetoothAdapter()?.bondedDevices.orEmpty()
            .filterNot { it.address == settings.value.ring?.address }
            .map { RingDevice(it.name ?: "Bluetooth device", it.address) }
            .sortedBy { it.name }
    }.getOrDefault(emptyList())

    fun connectHost(device: RingDevice) {
        val command = RingGestureService.command(app, RingGestureService.CONNECT_HOST)
            .putExtra(RingGestureService.HOST_ADDRESS, device.address)
        runCatching { app.startService(command) }
            .onFailure { showMessage("Could not request the host connection.") }
    }

    fun setDiscoverable(seconds: Int) {
        if (seconds > 0) mutableDiscoverableUntil.value = SystemClock.elapsedRealtime() + seconds * 1_000L
    }

    fun showMessage(text: String?) {
        mutableMessage.value = text
    }
}
