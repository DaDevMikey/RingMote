package io.github.dadevmikey.ringmote.service

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.service.quicksettings.TileService
import io.github.dadevmikey.ringmote.R
import io.github.dadevmikey.ringmote.actions.HidPresenterHandler
import io.github.dadevmikey.ringmote.actions.MediaActionHandler
import io.github.dadevmikey.ringmote.actions.PhoneActionHandler
import io.github.dadevmikey.ringmote.actions.PhoneStatus
import io.github.dadevmikey.ringmote.actions.WebhookActionHandler
import io.github.dadevmikey.ringmote.ble.GalaxyRingClient
import io.github.dadevmikey.ringmote.ble.PinchAction
import io.github.dadevmikey.ringmote.ble.PinchInterpreter
import io.github.dadevmikey.ringmote.ble.PinchPractice
import io.github.dadevmikey.ringmote.ble.RingBattery
import io.github.dadevmikey.ringmote.ble.PracticeState
import io.github.dadevmikey.ringmote.data.Mode
import io.github.dadevmikey.ringmote.data.PhoneAction
import io.github.dadevmikey.ringmote.data.RingMoteApp
import io.github.dadevmikey.ringmote.data.RingSettings
import io.github.dadevmikey.ringmote.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class Connection(val label: String) {
    DISCONNECTED("Disconnected"), CONNECTING("Connecting"), CONNECTED("Connected"), STOPPING("Stopping")
}

data class SessionState(
    val connection: Connection = Connection.DISCONNECTED,
    val deadline: Long? = null,
    val pulses: Long = 0,
    val lastAction: PinchAction? = null,
    val detail: String? = null,
    val delivery: String? = null,
    val hidReady: Boolean = false,
    val host: String? = null,
    val hidDetail: String? = null,
    val practice: PracticeState? = null,
    val battery: RingBattery? = null,
    val phone: PhoneStatus? = null
) {
    val active: Boolean get() = connection != Connection.DISCONNECTED
}

class RingGestureService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var timeout: Job? = null
    private var practiceTimeout: Job? = null
    private var practice: PinchPractice? = null
    private var actions: Job? = null
    private var client: GalaxyRingClient? = null
    private var interpreter: PinchInterpreter? = null
    private var presenter: HidPresenterHandler? = null
    private var phone: PhoneActionHandler? = null
    private var settings: RingSettings? = null
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            STOP -> if (settings != null) endSession() else stopSelf()
            EXPIRE -> if (settings != null) expired() else stopSelf()
            PHONE_TIMER_EXPIRED -> if (settings == null) stopSelf() else phone?.onTimerWakeup()
            CONNECT_HOST -> {
                val address = intent.getStringExtra(HOST_ADDRESS)
                if (settings == null) {
                    stopSelf()
                } else if (state.value.hidReady && address != null && Build.VERSION.SDK_INT >= 28 &&
                    presenter?.connect(address) != true
                ) {
                    mutable.value = state.value.copy(hidDetail = "Could not connect to that paired host.")
                }
            }
            START, START_TRAINING -> if (settings == null) startSession(intent.action == START_TRAINING)
            PRACTICE_ATTEMPT -> {
                if (settings == null) stopSelf()
                else if (state.value.connection == Connection.CONNECTED && !expired()) {
                    val goal = if (intent.getBooleanExtra(PRACTICE_TWO, false)) PinchAction.DOUBLE else PinchAction.SINGLE
                    practice?.let {
                        it.begin(goal, SystemClock.elapsedRealtime())
                        publishPractice(it)
                    }
                }
            }
            else -> if (settings == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startSession(training: Boolean) {
        val config = (application as RingMoteApp).settings.state.value
        val ring = config.ring
        if (ring == null) {
            finishSession("Select a paired Galaxy Ring first.")
            return
        }
        settings = config
        val deadline = if (training) SystemClock.elapsedRealtime() + 15 * 60_000L
        else config.timeoutHours.takeIf { it > 0 }?.let { SystemClock.elapsedRealtime() + it * 3_600_000L }
        val coach = if (training) PinchPractice(config.doubleWindowMs) else null
        practice = coach
        val starting = SessionState(connection = Connection.CONNECTING, deadline = deadline, practice = coach?.state)
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Ring listening", NotificationManager.IMPORTANCE_LOW)
            )
            val note = notification(starting, config.mode)
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIFICATION, note)
            }
            foreground = true
        } catch (_: RuntimeException) {
            finishSession("Android could not start listening. Check Bluetooth permissions and try from RingMote.")
            return
        }

        mutable.value = starting
        refreshTile()
        if (!training) configureActions(config)
        deadline?.let {
            // The coroutine handles the deadline while awake. An inexact wakeup also covers deep sleep.
            getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP, it, expiryIntent()
            )
            timeout = scope.launch {
                delay((it - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                endSession("Session timer expired.")
            }
        }
        client = GalaxyRingClient(
            context = this,
            onReady = {
                if (!expired()) updateConnection(Connection.CONNECTED)
            },
            onPinch = { receivedAt ->
                if (!expired()) {
                    mutable.value = state.value.copy(pulses = state.value.pulses + 1)
                    if (config.haptics) vibrate()
                    if (coach == null) interpreter?.onPinch(receivedAt)
                    else {
                        coach.record(receivedAt)
                        publishPractice(coach)
                    }
                }
            },
            onBattery = { battery -> mutable.value = state.value.copy(battery = battery) },
            onClosed = ::finishSession
        )
        client?.connect(ring.address)
    }

    private fun configureActions(config: RingSettings) {
        if (config.mode == Mode.PRESENTER && Build.VERSION.SDK_INT >= 28) {
            presenter = HidPresenterHandler(this) { ready, host, message ->
                mutable.value = state.value.copy(hidReady = ready, host = host, hidDetail = message)
            }.also { it.start() }
        } else if (config.mode == Mode.PRESENTER) {
            mutable.value = state.value.copy(hidDetail = "Presentation mode needs Android 9 or later.")
        }

        if (config.mode == Mode.PHONE) {
            mutable.value = state.value.copy(phone = PhoneStatus())
            phone = PhoneActionHandler(
                context = this,
                timerMinutes = config.phoneTimerMinutes,
                timerWakeup = PendingIntent.getService(this, 4, command(this, PHONE_TIMER_EXPIRED), PendingIntent.FLAG_IMMUTABLE),
                enableTorch = config.phoneSingle == PhoneAction.FLASHLIGHT || config.phoneDouble == PhoneAction.FLASHLIGHT,
                onStatus = { status -> mutable.value = state.value.copy(phone = status) },
                onError = { message -> mutable.value = state.value.copy(delivery = message) }
            )
        }

        val queue = Channel<PinchAction>(capacity = 8)
        val media = MediaActionHandler(this)
        val webhook = WebhookActionHandler(this)
        actions = scope.launch {
            for (action in queue) {
                if (expired()) break
                val single = action == PinchAction.SINGLE
                val result = try {
                    when (config.mode) {
                        Mode.MEDIA -> {
                            media.send(if (single) config.mediaSingle else config.mediaDouble)
                            null
                        }
                        Mode.PHONE -> phone?.send(if (single) config.phoneSingle else config.phoneDouble)
                        Mode.PRESENTER -> {
                            val key = if (single) config.presenterSingle else config.presenterDouble
                            when {
                                Build.VERSION.SDK_INT < 28 -> "Presentation mode needs Android 9 or later."
                                presenter?.send(key) == true -> null
                                else -> "Connect a Bluetooth presentation host."
                            }
                        }
                        Mode.WEBHOOK -> webhook.send(
                            action, if (single) config.singleUrl else config.doubleUrl,
                            config.broadcastAction, config.broadcastPackage
                        )
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    "Action could not be delivered."
                }
                mutable.value = state.value.copy(delivery = result)
            }
        }
        interpreter = PinchInterpreter(scope, config.debounceMs, config.doubleWindowMs) { action ->
            if (!expired() && state.value.connection == Connection.CONNECTED) {
                mutable.value = state.value.copy(lastAction = action, delivery = null)
                if (queue.trySend(action).isFailure) {
                    mutable.value = state.value.copy(delivery = "Too many pending actions.")
                }
            }
        }
    }

    private fun publishPractice(coach: PinchPractice) {
        val previousDeadline = state.value.practice?.deadline
        val attempt = coach.state
        mutable.value = state.value.copy(practice = attempt)
        if (previousDeadline == attempt.deadline) return

        practiceTimeout?.cancel()
        practiceTimeout = attempt.deadline?.let { deadline ->
            scope.launch {
                delay((deadline + 1 - SystemClock.elapsedRealtime()).coerceAtLeast(1))
                coach.expire(SystemClock.elapsedRealtime())
                mutable.value = state.value.copy(practice = coach.state)
            }
        }
    }

    private fun expired(): Boolean {
        val deadline = state.value.deadline ?: return false
        if (SystemClock.elapsedRealtime() < deadline) return false
        endSession("Session timer expired.")
        return true
    }

    private fun endSession(reason: String? = null) {
        if (state.value.connection == Connection.STOPPING) return
        interpreter?.reset()
        actions?.cancel()
        phone?.close()
        phone = null
        mutable.value = state.value.copy(phone = null)
        practiceTimeout?.cancel()
        timeout?.cancel()
        updateConnection(Connection.STOPPING)
        client?.stop(reason) ?: finishSession(reason)
    }

    private fun finishSession(reason: String?) {
        release()
        mutable.value = SessionState(detail = reason)
        refreshTile()
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE)
        foreground = false
        stopSelf()
    }

    private fun expiryIntent() = PendingIntent.getService(
        this, 3, command(this, EXPIRE), PendingIntent.FLAG_IMMUTABLE
    )

    private fun release() {
        if (state.value.deadline != null) {
            getSystemService(AlarmManager::class.java).cancel(expiryIntent())
        }
        timeout?.cancel()
        practiceTimeout?.cancel()
        practice = null
        interpreter?.reset()
        interpreter = null
        actions?.cancel()
        phone?.close()
        phone = null
        if (Build.VERSION.SDK_INT >= 28) presenter?.close()
        presenter = null
        client?.release()
        client = null
        settings = null
    }

    override fun onDestroy() {
        val wasActive = state.value.active
        release()
        scope.cancel()
        if (wasActive) {
            mutable.value = SessionState(detail = "Android ended the listening session.")
            refreshTile()
        }
        super.onDestroy()
    }

    private fun updateConnection(connection: Connection) {
        mutable.value = state.value.copy(connection = connection)
        val mode = settings?.mode ?: return
        if (foreground) getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION, notification(state.value, mode))
    }

    private fun refreshTile() {
        TileService.requestListeningState(this, ComponentName(this, RingMoteTileService::class.java))
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java).defaultVibrator
        } else getSystemService(Vibrator::class.java)
        if (vibrator.hasVibrator()) vibrator.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE))
    }

    private fun notification(session: SessionState, mode: Mode): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, command(this, STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_ring)
            .setContentTitle("RingMote · ${if (session.practice != null) "Gesture training" else mode.label}")
            .setContentText(session.connection.label)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    companion object {
        const val START = "io.github.dadevmikey.ringmote.START"
        const val START_TRAINING = "io.github.dadevmikey.ringmote.START_TRAINING"
        const val PRACTICE_ATTEMPT = "io.github.dadevmikey.ringmote.PRACTICE_ATTEMPT"
        const val PRACTICE_TWO = "io.github.dadevmikey.ringmote.PRACTICE_TWO"
        const val STOP = "io.github.dadevmikey.ringmote.STOP"
        private const val PHONE_TIMER_EXPIRED = "io.github.dadevmikey.ringmote.PHONE_TIMER_EXPIRED"
        private const val EXPIRE = "io.github.dadevmikey.ringmote.EXPIRE"
        const val CONNECT_HOST = "io.github.dadevmikey.ringmote.CONNECT_HOST"
        const val HOST_ADDRESS = "io.github.dadevmikey.ringmote.HOST_ADDRESS"
        private const val CHANNEL = "ring_session"
        private const val NOTIFICATION = 100
        private val mutable = MutableStateFlow(SessionState())
        val state = mutable.asStateFlow()

        fun command(context: Context, action: String) = Intent(context, RingGestureService::class.java).setAction(action)
    }
}
