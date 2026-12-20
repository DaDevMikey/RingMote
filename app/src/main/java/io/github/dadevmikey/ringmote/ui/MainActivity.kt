package io.github.dadevmikey.ringmote.ui

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.dadevmikey.ringmote.R
import io.github.dadevmikey.ringmote.ble.PinchAction
import io.github.dadevmikey.ringmote.ble.bluetoothAdapter
import io.github.dadevmikey.ringmote.ble.hasPermission
import io.github.dadevmikey.ringmote.ble.ringPermissions
import io.github.dadevmikey.ringmote.data.*
import io.github.dadevmikey.ringmote.service.Connection
import io.github.dadevmikey.ringmote.service.SessionState
import java.util.Locale
import kotlinx.coroutines.delay

open class MainActivity : ComponentActivity() {
    private var startFromTile by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        readTileRequest(intent)
        val launchReveal = savedInstanceState == null && intent.action == Intent.ACTION_MAIN &&
            intent.hasCategory(Intent.CATEGORY_LAUNCHER) && ValueAnimator.areAnimatorsEnabled()
        setContent {
            var showReveal by remember { mutableStateOf(launchReveal) }
            RingUiTheme {
                if (showReveal) RingLaunchReveal { showReveal = false }
                else RingMoteScreen(startFromTile, onTileRequestHandled = { startFromTile = false })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readTileRequest(intent)
    }

    private fun readTileRequest(intent: Intent) {
        startFromTile = this is TileEntryActivity && intent.getBooleanExtra(START_FROM_TILE, false)
        intent.removeExtra(START_FROM_TILE)
    }

    companion object {
        const val START_FROM_TILE = "io.github.dadevmikey.ringmote.START_FROM_TILE"
    }
}

class TileEntryActivity : MainActivity()

@Composable
@SuppressLint("MissingPermission")
private fun RingMoteScreen(
    startFromTile: Boolean,
    onTileRequestHandled: () -> Unit,
    model: RingViewModel = viewModel()
) {
    val context = LocalContext.current
    val settings by model.settings.collectAsStateWithLifecycle()
    val session by model.session.collectAsStateWithLifecycle()
    val discovery by model.discovery.collectAsStateWithLifecycle()
    val message by model.message.collectAsStateWithLifecycle()
    val advertisingUntil by model.discoverableUntil.collectAsStateWithLifecycle()
    var page by rememberSaveable { mutableStateOf("Home") }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var permissions by remember { mutableStateOf(ringPermissions.all(context::hasPermission)) }
    var bluetoothOn by remember { mutableStateOf(runCatching { context.bluetoothAdapter()?.isEnabled == true }.getOrDefault(false)) }
    var notificationAllowed by remember { mutableStateOf(Build.VERSION.SDK_INT <= 32 ||
        context.hasPermission(Manifest.permission.POST_NOTIFICATIONS)) }
    var permissionRequested by rememberSaveable { mutableStateOf(false) }
    var pendingScan by rememberSaveable { mutableStateOf(false) }
    var pendingStart by rememberSaveable { mutableStateOf(false) }
    var pendingTraining by rememberSaveable { mutableStateOf(false) }
    var chooseHost by rememberSaveable { mutableStateOf(false) }
    var hosts by remember { mutableStateOf(emptyList<RingDevice>()) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }

    fun refreshAccess() {
        permissions = ringPermissions.all(context::hasPermission)
        bluetoothOn = runCatching { context.bluetoothAdapter()?.isEnabled == true }.getOrDefault(false)
        notificationAllowed = Build.VERSION.SDK_INT <= 32 || context.hasPermission(Manifest.permission.POST_NOTIFICATIONS)
    }

    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refreshAccess()
        if (bluetoothOn) {
            if (pendingScan) model.scan()
            if (pendingStart) model.setListening(true, pendingTraining)
        }
        pendingScan = false
        pendingStart = false
        pendingTraining = false
    }
    fun withBluetooth(scan: Boolean = false, start: Boolean = false, training: Boolean = false) {
        refreshAccess()
        if (bluetoothOn) {
            pendingScan = false
            pendingStart = false
            pendingTraining = false
            if (scan) model.scan()
            if (start) model.setListening(true, training)
        } else {
            pendingScan = scan
            pendingStart = start
            pendingTraining = training
            runCatching { enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
                .onFailure {
                    pendingScan = false
                    pendingStart = false
                    pendingTraining = false
                    model.showMessage("Turn on Bluetooth in Android Settings.")
                }
        }
    }

    val bluetoothPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        refreshAccess()
        if (permissions && (pendingScan || pendingStart)) withBluetooth(pendingScan, pendingStart, pendingTraining)
        else if (!permissions) {
            pendingScan = false
            pendingStart = false
            pendingTraining = false
            model.showMessage("Allow the requested permissions to find and connect to your ring.")
        }
    }

    fun requestBluetooth(scan: Boolean = false, start: Boolean = false, training: Boolean = false) {
        if (ringPermissions.all(context::hasPermission)) withBluetooth(scan, start, training)
        else {
            permissionRequested = true
            pendingScan = scan
            pendingStart = start
            pendingTraining = training
            bluetoothPermission.launch(ringPermissions)
        }
    }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { refreshAccess() }
    val discoverable = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        model.setDiscoverable(it.resultCode)
    }
    fun advertise() {
        runCatching {
            discoverable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
        }.onFailure { model.showMessage("Could not make this phone discoverable.") }
    }
    val advertisePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) advertise() else model.showMessage("Allow Bluetooth advertising to pair a new host.")
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { refreshAccess() }
    LaunchedEffect(startFromTile) {
        if (startFromTile) {
            onTileRequestHandled()
            if (settings.onboarded && settings.ring != null && !session.active) requestBluetooth(start = true)
        }
    }
    LaunchedEffect(session.active, advertisingUntil) {
        while (session.active) {
            now = SystemClock.elapsedRealtime()
            delay(1_000)
        }
    }
    LaunchedEffect(page, step, settings.onboarded) {
        if (page != "Ring" && (settings.onboarded || step != 1)) model.stopScan()
    }
    fun navigate(destination: String) {
        if (page == "Training" && destination != page && session.practice != null && session.active) {
            model.setListening(false)
        }
        page = destination
    }

    val keepTrainingScreenOn = page == "Training" && session.practice != null &&
        session.connection == Connection.CONNECTED
    val window = (context as? Activity)?.window
    DisposableEffect(window, keepTrainingScreenOn) {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        val added = keepTrainingScreenOn && window != null && (window.attributes.flags and flag) == 0
        if (added) window?.addFlags(flag)
        onDispose { if (added) window?.clearFlags(flag) }
    }
    BackHandler(enabled = page != "Home" || (!settings.onboarded && step > 0)) {
        when {
            !settings.onboarded && step > 0 -> step--
            page == "Ring" -> navigate("Settings")
            else -> navigate("Home")
        }
    }

    val onboarding = !settings.onboarded
    val title = when {
        onboarding -> "RingMote"
        page == "Home" -> "RingMote"
        page == "Ring" -> "Choose your ring"
        page == "Training" -> "Gesture training"
        else -> "Settings"
    }
    val scroll = key(page, onboarding) { rememberScrollState() }
    RingScreenLayout(scroll, if (page == "Ring") "Settings" else page,
        navigationEnabled = !onboarding, onSelect = ::navigate) {
        if (onboarding || page != "Home") {
            Box(
                Modifier.fillMaxWidth().padding(top = 30.dp, bottom = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            }
        }
        message?.let {
            AssistCard(it) { TextButton(onClick = { model.showMessage(null) }) { Text("Dismiss") } }
        }
        if (onboarding) {
            LinearProgressIndicator(progress = { (step + 1).coerceAtMost(2) / 2f }, modifier = Modifier.fillMaxWidth())
            when (step) {
                0 -> BaseCard {
                    Text("Allow device access", style = MaterialTheme.typography.titleLarge)
                    Text(if (Build.VERSION.SDK_INT >= 31) {
                        "Nearby devices access lets RingMote find and connect to your paired Galaxy Ring."
                    } else "This Android version requires location permission for Bluetooth scanning. RingMote does not collect location.")
                    OutlinedButton(onClick = { requestBluetooth() }, enabled = !permissions) {
                        Text(if (permissions) "Bluetooth access granted" else "Allow Bluetooth access")
                    }
                    if (!permissions && permissionRequested) {
                        TextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)))
                        }) { Text("Open app permissions") }
                    }
                    if (!notificationAllowed && Build.VERSION.SDK_INT >= 33) {
                        Text("Notifications show listening status and give you a Stop button.")
                        TextButton(onClick = { notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("Allow notifications")
                        }
                    }
                    Button(onClick = { step = 1 }, enabled = permissions) { Text("Continue") }
                    TextButton(onClick = { model.finishSetup() }) { Text("Set up later") }
                }
                else -> {
                    RingPicker(settings, discovery, onScan = { requestBluetooth(scan = true) },
                        onSelected = { device -> model.finishSetup(device) })
                    if (settings.ring != null) {
                        Button(onClick = { model.finishSetup() }) { Text("Continue with selected ring") }
                    } else {
                        TextButton(onClick = { model.finishSetup() }) { Text("Set up later") }
                    }
                }
            }
            return@RingScreenLayout
        }

        when (page) {
            "Training" -> TrainingContent(
                session = session,
                pairingWindowMs = settings.doubleWindowMs,
                onStart = {
                    if (settings.ring == null) navigate("Settings")
                    else requestBluetooth(start = true, training = true)
                },
                onStop = { model.setListening(false) },
                onAttempt = model::startPractice
            )
            "Settings" -> {
                BaseCard {
                    Text("Galaxy Ring", style = MaterialTheme.typography.titleLarge)
                    Text(settings.ring?.name ?: "No ring selected")
                    OutlinedButton(onClick = { navigate("Ring") }, enabled = !session.active) {
                        Text("Choose ring")
                    }
                }
                QuickSettingsCard()
                if (!permissions || !notificationAllowed) BaseCard {
                    Text("App permissions", style = MaterialTheme.typography.titleLarge)
                    if (!permissions) {
                        TextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)))
                        }) { Text("Open Bluetooth permissions") }
                    }
                    if (!notificationAllowed && Build.VERSION.SDK_INT >= 33) {
                        TextButton(onClick = {
                            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                        }) { Text("Open notification settings") }
                    }
                }
                SettingsContent(settings, session.active, model::update)
                BaseCard {
                    Text("About RingMote", style = MaterialTheme.typography.titleLarge)
                    Text("By DaDevMikey and contributors · MIT License")
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/DaDevMikey/RingMote")))
                        }.onFailure { model.showMessage("Could not open the RingMote repository.") }
                    }) { Text("Source and credits") }
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(
                                "https://github.com/DaDevMikey/RingMote/blob/main/PRIVACY.md"
                            )))
                        }.onFailure { model.showMessage("Could not open the privacy policy.") }
                    }) { Text("Privacy policy") }
                }
            }
            "Ring" -> RingPicker(settings, discovery, onScan = { requestBluetooth(scan = true) },
                onSelected = { device ->
                    model.update { it.copy(ring = device) }
                    navigate("Settings")
                })
            else -> {
                Dashboard(
                    settings, session, now, discovery.scanning,
                    onToggle = { enabled ->
                        if (enabled) {
                            if (settings.ring == null) navigate("Settings") else requestBluetooth(start = true)
                        } else model.setListening(false)
                    },
                    onMode = { mode -> model.update { it.copy(mode = mode) } },
                    update = model::update
                )
                if (settings.mode == Mode.PRESENTER && session.practice == null) {
                    PresenterCard(
                        session, advertisingUntil > now,
                        onPair = {
                            if (Build.VERSION.SDK_INT >= 31 && !context.hasPermission(Manifest.permission.BLUETOOTH_ADVERTISE)) {
                                advertisePermission.launch(Manifest.permission.BLUETOOTH_ADVERTISE)
                            } else advertise()
                        },
                        onHost = {
                            hosts = model.pairedHosts()
                            chooseHost = true
                        }
                    )
                }
            }
        }
    }

    if (chooseHost) AlertDialog(
        onDismissRequest = { chooseHost = false },
        title = { Text("Paired presentation hosts") },
        text = {
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                if (hosts.isEmpty()) Text("Pair this phone from your computer’s Bluetooth settings first.")
                hosts.forEach { device ->
                    TextButton(onClick = { chooseHost = false; model.connectHost(device) }) {
                        Text("${device.name} · ${device.address.takeLast(5)}")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { chooseHost = false }) { Text("Close") } }
    )
}

@Composable
private fun AssistCard(text: String, action: @Composable () -> Unit = {}) {
    BaseCard { Text(text); action() }
}

@Composable
private fun RingPicker(
    settings: RingSettings,
    discovery: DiscoveryState,
    onScan: () -> Unit,
    onSelected: (RingDevice) -> Unit
) {
    BaseCard {
        Text("Paired Galaxy Ring", style = MaterialTheme.typography.titleLarge)
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            GalaxyRingRender(Modifier.widthIn(max = 196.dp).fillMaxWidth(), height = 128.dp)
        }
        Text("Pair your ring in Galaxy Wearable first, then select it here.")
        OutlinedButton(onClick = onScan, enabled = !discovery.scanning) {
            Text(if (discovery.scanning) "Scanning…" else "Find paired rings")
        }
        settings.ring?.let { Text("Selected · ${it.name}") }
        discovery.devices.forEach { device ->
            OutlinedButton(onClick = { onSelected(device) }, modifier = Modifier.fillMaxWidth()) {
                Text("${device.name} · ${device.address.takeLast(5)}")
            }
        }
        discovery.message?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun Dashboard(
    settings: RingSettings,
    session: SessionState,
    now: Long,
    scanning: Boolean,
    onToggle: (Boolean) -> Unit,
    onMode: (Mode) -> Unit,
    update: ((RingSettings) -> RingSettings) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val isConnected = session.connection == Connection.CONNECTED
    val battery = session.battery
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.fillMaxWidth().background(
                Brush.radialGradient(listOf(Color(0xFF202C3D), Color(0xFF101722), colors.background))
            ),
            contentAlignment = Alignment.Center
        ) {
            GalaxyRingRender(Modifier.widthIn(max = 374.dp).fillMaxWidth(), height = 234.dp)
        }
        Text(
            settings.ring?.name ?: "Galaxy Ring",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(vertical = 4.dp)
        )
    }

    BaseCard {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            RingStatusField(
                modifier = Modifier.weight(1f),
                icon = R.drawable.ic_oui_bluetooth,
                label = "Connection",
                value = if (scanning) "Scanning" else session.connection.label,
                emphasized = isConnected
            )
            RingStatusField(
                modifier = Modifier.weight(1f),
                icon = R.drawable.ic_oui_battery,
                label = "Battery",
                value = when {
                    battery != null -> "${battery.percentage}%"
                    isConnected -> "No reading yet"
                    else -> "Connect to read"
                },
                emphasized = battery != null,
                detail = if (battery?.charging == true) "Charging" else null
            )
        }
        session.detail?.let { Text(it, color = colors.onSurfaceVariant) }
        HorizontalDivider()
        val timer = session.deadline?.let { deadline ->
            val seconds = ((deadline - now + 999) / 1000).coerceAtLeast(0)
            String.format(Locale.getDefault(), "%d:%02d:%02d remaining", seconds / 3600, seconds / 60 % 60, seconds % 60)
        } ?: if (settings.timeoutHours == 0) "Always on" else "${settings.timeoutHours} h session limit"
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (session.practice != null) "Gesture training" else "Gesture listening",
                    style = MaterialTheme.typography.titleMedium)
                Text(timer, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Switch(
                checked = session.active,
                onCheckedChange = onToggle,
                modifier = Modifier.semantics { contentDescription = "Gesture listening" },
                enabled = session.connection != Connection.STOPPING
            )
        }
    }
    SettingChoice("Action mode", settings.mode, Mode.entries, !session.active, { it.label }, onMode)
    if (settings.mode == Mode.PHONE) BaseCard {
        Text("Phone Controls", style = MaterialTheme.typography.titleLarge)
        if (session.active) Text("Stop listening to change phone controls.")
        SettingChoice(PinchAction.SINGLE.gestureLabel, settings.phoneSingle, PhoneAction.entries,
            !session.active, { it.label }) { action -> update { it.copy(phoneSingle = action) } }
        SettingChoice(PinchAction.DOUBLE.gestureLabel, settings.phoneDouble, PhoneAction.entries,
            !session.active, { it.label }) { action -> update { it.copy(phoneDouble = action) } }
        SettingChoice("Timer duration", settings.phoneTimerMinutes, phoneTimerOptions,
            !session.active, { "$it min" }) { minutes -> update { it.copy(phoneTimerMinutes = minutes) } }
        Text("Repeat the timer gesture to cancel it. The timer runs during a listening session.")
        session.phone?.let { status ->
            status.torchOn?.let { Text(if (it) "Flashlight on" else "Flashlight off") }
            status.timerDeadline?.let { deadline ->
                val seconds = ((deadline - now + 999) / 1_000).coerceAtLeast(0)
                Text(String.format(Locale.getDefault(), "Timer · %d:%02d remaining", seconds / 60, seconds % 60))
            }
            status.alert?.let { Text(it.label, color = colors.onPrimaryContainer) }
        }
    }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(session.pulses) {
        if (session.pulses > 0) {
            scale.snapTo(0.82f)
            scale.animateTo(1f, spring(dampingRatio = 0.35f))
        } else scale.snapTo(1f)
    }
    BaseCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(52.dp).scale(scale.value).background(MaterialTheme.colorScheme.primaryContainer, CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                Box(Modifier.size(21.dp).border(2.dp, MaterialTheme.colorScheme.primary, CircleShape))
            }
            Column {
                Text("Pinch tester", style = MaterialTheme.typography.titleMedium)
                Text(when (session.pulses) {
                    0L -> "Double-pinch to see a pulse"
                    1L -> "1 double-pinch detected"
                    else -> "${session.pulses} double-pinches detected"
                })
                session.lastAction?.let {
                    Text("Last action · ${it.gestureLabel}")
                }
            }
        }
        Text("For two, double-pinch, release your fingers, then double-pinch again.")
        session.delivery?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

@Composable
private fun RingStatusField(
    modifier: Modifier,
    icon: Int,
    label: String,
    value: String,
    emphasized: Boolean,
    detail: String? = null
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(20.dp),
                tint = colors.onSurfaceVariant)
            Text(label, style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        }
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            color = if (emphasized) colors.onPrimaryContainer else colors.onSurface
        )
        detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
    }
}

@Composable
private fun PresenterCard(session: SessionState, advertising: Boolean, onPair: () -> Unit, onHost: () -> Unit) {
    BaseCard {
        Text("Bluetooth keyboard", style = MaterialTheme.typography.titleLarge)
        Text(when {
            session.host != null -> "Connected · ${session.host}"
            advertising && session.hidReady -> "Advertising · Select this phone on your computer"
            else -> "Disconnected"
        })
        if (!session.active) {
            Text(if (Build.VERSION.SDK_INT < 28) "Presentation mode needs Android 9 or later."
                else "Start listening to register the phone as a keyboard.")
        }
        session.hidDetail?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (session.hidReady && session.host == null) {
            OutlinedButton(onClick = onPair) { Text("Pair a computer") }
            TextButton(onClick = onHost) { Text("Connect a paired computer") }
        }
    }
}

internal val PinchAction.gestureLabel: String
    get() = when (this) {
        PinchAction.SINGLE -> "One double-pinch"
        PinchAction.DOUBLE -> "Two double-pinches"
    }
