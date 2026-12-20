package io.github.dadevmikey.ringmote.actions

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import io.github.dadevmikey.ringmote.data.PhoneAction

enum class PhoneAlert(val label: String) {
    FIND_PHONE("Phone is ringing"), TIMER("Timer finished")
}

data class PhoneStatus(
    val torchOn: Boolean? = null,
    val timerDeadline: Long? = null,
    val alert: PhoneAlert? = null
)

class PhoneActionHandler(
    private val context: Context,
    private val timerMinutes: Int,
    private val timerWakeup: PendingIntent,
    enableTorch: Boolean,
    private val onStatus: (PhoneStatus) -> Unit,
    private val onError: (String) -> Unit
) {
    private val handler = Handler(Looper.getMainLooper())
    private val camera = context.getSystemService(CameraManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val cameraId = if (enableTorch) runCatching {
        camera.cameraIdList.firstOrNull {
            val info = camera.getCameraCharacteristics(it)
            info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true &&
                info.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        }
    }.getOrNull() else null
    private var status = PhoneStatus()
    private var ownsTorch = false
    private var sound: Ringtone? = null
    private val finishTimer = Runnable(::onTimerWakeup)
    private val timerAlarm = AlarmManager.OnAlarmListener(::onTimerWakeup)
    private val stopSound = Runnable(::stopAlert)
    private var closed = false

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) {
            if (id != cameraId || closed) return
            if (!enabled) ownsTorch = false
            update(status.copy(torchOn = enabled))
        }

        override fun onTorchModeUnavailable(id: String) {
            if (id != cameraId || closed) return
            ownsTorch = false
            update(status.copy(torchOn = null))
        }
    }
    private val watchingTorch = cameraId != null &&
        runCatching { camera.registerTorchCallback(torchCallback, handler) }.isSuccess

    fun send(action: PhoneAction): String? = when (action) {
        PhoneAction.FLASHLIGHT -> toggleTorch()
        PhoneAction.FIND_PHONE -> {
            if (status.alert == PhoneAlert.FIND_PHONE) {
                stopAlert()
                null
            } else playAlert(PhoneAlert.FIND_PHONE)
        }
        PhoneAction.TIMER -> {
            toggleTimer()
            null
        }
        PhoneAction.VOLUME_UP -> changeVolume(AudioManager.ADJUST_RAISE)
        PhoneAction.VOLUME_DOWN -> changeVolume(AudioManager.ADJUST_LOWER)
        PhoneAction.VOLUME_MUTE -> changeVolume(AudioManager.ADJUST_TOGGLE_MUTE)
    }

    private fun toggleTorch(): String? {
        val id = cameraId ?: return "This phone has no supported flashlight."
        val enabled = status.torchOn ?: return "The flashlight is unavailable."
        return runCatching {
            camera.setTorchMode(id, !enabled)
            ownsTorch = !enabled
            update(status.copy(torchOn = !enabled))
            null
        }.getOrElse { "The flashlight is busy or unavailable." }
    }

    private fun changeVolume(direction: Int): String? {
        if (audio.isVolumeFixed) return "This device has fixed media volume."
        return runCatching {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
            null
        }.getOrElse { "Android could not change media volume." }
    }

    private fun toggleTimer() {
        if (status.alert == PhoneAlert.TIMER) {
            stopAlert()
        } else if (status.timerDeadline != null) {
            cancelTimer()
        } else {
            val duration = timerMinutes * 60_000L
            val deadline = SystemClock.elapsedRealtime() + duration
            update(status.copy(timerDeadline = deadline))
            handler.postDelayed(finishTimer, duration)
            // The listener gives the running service an exact alarm where Android permits it.
            // The inexact wakeup is a fallback while the CPU is asleep.
            runCatching { alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, "RingMote timer", timerAlarm, handler) }
            runCatching { alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, deadline, timerWakeup) }
        }
    }

    fun onTimerWakeup() {
        val deadline = status.timerDeadline ?: return
        if (SystemClock.elapsedRealtime() < deadline) return
        cancelTimer()
        playAlert(PhoneAlert.TIMER)?.let(onError)
    }

    private fun cancelTimer() {
        handler.removeCallbacks(finishTimer)
        alarms.cancel(timerAlarm)
        alarms.cancel(timerWakeup)
        update(status.copy(timerDeadline = null))
    }

    private fun playAlert(alert: PhoneAlert): String? {
        if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == 0) return "Phone alarm volume is muted."
        stopAlert()
        val ringtone = runCatching {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            RingtoneManager.getRingtone(context, uri)?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
            }
        }.getOrNull() ?: return "The phone has no available alarm sound."

        return runCatching {
            sound = ringtone
            ringtone.play()
            update(status.copy(alert = alert))
            handler.postDelayed(stopSound, if (alert == PhoneAlert.FIND_PHONE) 30_000 else 15_000)
            null
        }.getOrElse {
            stopAlert()
            "Android could not play the alarm sound."
        }
    }

    private fun stopAlert() {
        handler.removeCallbacks(stopSound)
        sound?.let { runCatching { it.stop() } }
        sound = null
        if (status.alert != null) update(status.copy(alert = null))
    }

    private fun update(value: PhoneStatus) {
        if (value == status) return
        status = value
        if (!closed) onStatus(value)
    }

    fun close() {
        closed = true
        cancelTimer()
        stopAlert()
        if (watchingTorch) runCatching { camera.unregisterTorchCallback(torchCallback) }
        if (ownsTorch) cameraId?.let { id -> runCatching { camera.setTorchMode(id, false) } }
    }
}
