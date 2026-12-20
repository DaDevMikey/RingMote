package io.github.dadevmikey.ringmote.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.dadevmikey.ringmote.actions.WebhookActionHandler
import io.github.dadevmikey.ringmote.ble.PinchAction
import io.github.dadevmikey.ringmote.data.*
import kotlin.math.roundToInt

@Composable
internal fun SettingsContent(
    settings: RingSettings,
    active: Boolean,
    update: ((RingSettings) -> RingSettings) -> Unit
) {
    val enabled = !active
    if (active) Text("Stop listening to change session settings.")
    BaseCard {
        Text("Session", style = MaterialTheme.typography.titleLarge)
        SettingChoice("Auto-off", settings.timeoutHours, listOf(1, 2, 4, 8, 0), enabled,
            { if (it == 0) "Always on" else "$it h" }) { hours -> update { it.copy(timeoutHours = hours) } }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Phone haptic feedback", Modifier.weight(1f))
            Switch(settings.haptics, { value -> update { it.copy(haptics = value) } }, enabled = enabled)
        }
    }
    BaseCard {
        Text("Gesture timing", style = MaterialTheme.typography.titleLarge)
        TimingSlider("One double-pinch debounce", settings.debounceMs, enabled) { ms -> update { it.copy(debounceMs = ms) } }
        TimingSlider("Time between double-pinches", settings.doubleWindowMs, enabled, MAX_DOUBLE_WINDOW_MS) { ms ->
            update { it.copy(doubleWindowMs = ms) }
        }
        Text("The first double-pinch waits ${maxOf(settings.debounceMs, settings.doubleWindowMs)} ms for a possible second double-pinch.")
    }
    BaseCard {
        Text("Phone Controls", style = MaterialTheme.typography.titleLarge)
        SettingChoice(PinchAction.SINGLE.gestureLabel, settings.phoneSingle, PhoneAction.entries, enabled, { it.label }) { action ->
            update { it.copy(phoneSingle = action) }
        }
        SettingChoice(PinchAction.DOUBLE.gestureLabel, settings.phoneDouble, PhoneAction.entries, enabled, { it.label }) { action ->
            update { it.copy(phoneDouble = action) }
        }
        SettingChoice("Timer duration", settings.phoneTimerMinutes, phoneTimerOptions, enabled, { "$it min" }) { minutes ->
            update { it.copy(phoneTimerMinutes = minutes) }
        }
        Text("Repeat the timer gesture to cancel it. The timer runs during a listening session.")
    }
    BaseCard {
        Text("Media Control", style = MaterialTheme.typography.titleLarge)
        SettingChoice(PinchAction.SINGLE.gestureLabel, settings.mediaSingle, MediaKey.entries, enabled, { it.label }) { key ->
            update { it.copy(mediaSingle = key) }
        }
        SettingChoice(PinchAction.DOUBLE.gestureLabel, settings.mediaDouble, MediaKey.entries, enabled, { it.label }) { key ->
            update { it.copy(mediaDouble = key) }
        }
    }
    BaseCard {
        Text("Presentation Clicker", style = MaterialTheme.typography.titleLarge)
        SettingChoice(PinchAction.SINGLE.gestureLabel, settings.presenterSingle, PresenterKey.entries, enabled, { it.label }) { key ->
            update { it.copy(presenterSingle = key) }
        }
        SettingChoice(PinchAction.DOUBLE.gestureLabel, settings.presenterDouble, PresenterKey.entries, enabled, { it.label }) { key ->
            update { it.copy(presenterDouble = key) }
        }
    }
    BaseCard {
        Text("Webhook / Custom", style = MaterialTheme.typography.titleLarge)
        Text("Set a POST URL for either gesture. Use HTTPS for requests that carry secrets.")
        Endpoint("${PinchAction.SINGLE.gestureLabel} URL", settings.singleUrl, enabled) { value -> update { it.copy(singleUrl = value) } }
        Endpoint("${PinchAction.DOUBLE.gestureLabel} URL", settings.doubleUrl, enabled) { value -> update { it.copy(doubleUrl = value) } }
        val broadcastError = settings.broadcastAction.isNotBlank() != settings.broadcastPackage.isNotBlank()
        OutlinedTextField(settings.broadcastAction, { value -> update { it.copy(broadcastAction = value.trim()) } },
            modifier = Modifier.fillMaxWidth(), label = { Text("Broadcast action") }, enabled = enabled,
            singleLine = true, isError = broadcastError)
        OutlinedTextField(settings.broadcastPackage, { value -> update { it.copy(broadcastPackage = value.trim()) } },
            modifier = Modifier.fillMaxWidth(), label = { Text("Receiver app package") }, enabled = enabled,
            singleLine = true, isError = broadcastError, supportingText = {
                Text("For an optional targeted broadcast, fill in both fields.")
            })
    }
}

@Composable
private fun TimingSlider(
    label: String,
    value: Int,
    enabled: Boolean,
    maxMs: Int = 1500,
    onChange: (Int) -> Unit
) {
    var draft by remember(value) { mutableFloatStateOf(value.toFloat()) }
    Text("$label · ${draft.roundToInt()} ms")
    Slider(value = draft, onValueChange = { draft = it }, valueRange = 500f..maxMs.toFloat(), steps = (maxMs - 500) / 50 - 1,
        enabled = enabled, onValueChangeFinished = { onChange(draft.roundToInt()) })
}

@Composable
private fun Endpoint(label: String, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    val invalid = value.isNotBlank() && !WebhookActionHandler.isValidUrl(value)
    OutlinedTextField(
        value, { onChange(it.trim()) }, modifier = Modifier.fillMaxWidth(),
        label = { Text(label) }, singleLine = true, enabled = enabled, isError = invalid,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        supportingText = if (invalid) {{ Text("Enter a full HTTP or HTTPS URL.") }} else null
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> SettingChoice(
    label: String,
    selected: T,
    options: List<T>,
    enabled: Boolean,
    display: (T) -> String,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val menuWidth = maxWidth
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(display(selected), Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                ExposedDropdownMenuDefaults.TrailingIcon(expanded && enabled)
            }
            DropdownMenu(
                expanded = expanded && enabled,
                onDismissRequest = { expanded = false },
                modifier = Modifier.width(menuWidth)
            ) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(display(option)) }, onClick = {
                        expanded = false
                        onSelect(option)
                    })
                }
            }
        }
    }
}
