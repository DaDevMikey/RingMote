package io.github.dadevmikey.ringmote.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.dadevmikey.ringmote.ble.PRACTICE_LATE_OBSERVATION_MS
import io.github.dadevmikey.ringmote.ble.PinchAction
import io.github.dadevmikey.ringmote.ble.PracticePhase
import io.github.dadevmikey.ringmote.ble.PracticeState
import io.github.dadevmikey.ringmote.service.Connection
import io.github.dadevmikey.ringmote.service.SessionState
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
internal fun TrainingContent(
    session: SessionState,
    pairingWindowMs: Int,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onAttempt: (PinchAction) -> Unit
) {
    var goal by rememberSaveable { mutableStateOf(PinchAction.DOUBLE) }
    val practice = session.practice
    BaseCard {
        if (practice == null) {
            Text("Connect your ring for practice", style = MaterialTheme.typography.titleLarge)
            Text("See what the ring detects without sending keys, media commands or webhooks.")
            session.detail?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (session.active) {
                OutlinedButton(onClick = onStop, enabled = session.connection != Connection.STOPPING) {
                    Text("Stop action session")
                }
            } else {
                Button(onClick = onStart) { Text("Start training") }
            }
        } else {
            Text(session.connection.label, style = MaterialTheme.typography.titleLarge)
            Text("${session.pulses} double-pinches reported by the ring")
            OutlinedButton(onClick = onStop, enabled = session.connection != Connection.STOPPING) {
                Text("End training")
            }
        }
    }

    if (practice == null || session.connection != Connection.CONNECTED) return

    val waiting = practice.deadline != null
    val displayedGoal = if (waiting || practice.phase != PracticePhase.IDLE) practice.goal else goal
    val firstReceived = practice.phase in setOf(
        PracticePhase.SECOND, PracticePhase.COMPLETE, PracticePhase.NO_SECOND, PracticePhase.TOO_LATE
    )
    val secondReceived = displayedGoal == PinchAction.DOUBLE &&
        practice.phase in setOf(PracticePhase.COMPLETE, PracticePhase.TOO_LATE)

    BaseCard {
        Text("Practice attempt", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = goal == PinchAction.SINGLE, enabled = !waiting,
                onClick = { goal = PinchAction.SINGLE }, label = { Text("One gesture") })
            FilterChip(selected = goal == PinchAction.DOUBLE, enabled = !waiting,
                onClick = { goal = PinchAction.DOUBLE }, label = { Text("Two gestures") })
        }
        Text(if (goal == PinchAction.DOUBLE) {
            "Pinch twice quickly. Fully release, then pinch twice again within ${seconds(pairingWindowMs.toLong())}."
        } else "Touch your thumb and finger together twice quickly, then release.")

        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)
        ) {
            PracticeIndicator("First", firstReceived)
            if (displayedGoal == PinchAction.DOUBLE) PracticeIndicator("Second", secondReceived)
        }

        Text(
            practiceFeedback(practice, pairingWindowMs),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium
        )
        when (practice.phase) {
            PracticePhase.NO_FIRST -> Text("Try two quick taps against the finger wearing the ring.")
            PracticePhase.NO_SECOND -> Text("Fully separate your fingers, pause briefly, then repeat the quick pair of taps.")
            PracticePhase.TOO_LATE -> Text("Try starting the second double-pinch sooner.")
            else -> Unit
        }
        PracticeCountdown(practice)
        Button(onClick = { onAttempt(goal) }, enabled = !waiting) {
            Text(if (practice.completed == 0) "Start attempt" else "Try again")
        }
        if (practice.completed > 0) {
            Text("${practice.successful} of ${practice.completed} attempts on time",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PracticeIndicator(label: String, received: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.size(64.dp)
                .background(if (received) colors.primaryContainer else colors.surfaceContainerHigh, CircleShape)
                .border(1.dp, if (received) colors.primary else colors.outlineVariant, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(24.dp).border(2.dp, if (received) colors.onPrimaryContainer else colors.outline, CircleShape))
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun PracticeCountdown(practice: PracticeState) {
    val deadline = practice.deadline ?: return
    var remaining by remember(deadline) {
        mutableLongStateOf((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
    }
    LaunchedEffect(deadline) {
        while (remaining > 0) {
            delay(100)
            remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        }
    }
    if (practice.phase == PracticePhase.SECOND && remaining <= PRACTICE_LATE_OBSERVATION_MS) {
        Text("Timing window closed. Watching for a late second gesture.")
    } else {
        val timeLeft = if (practice.phase == PracticePhase.SECOND) remaining - PRACTICE_LATE_OBSERVATION_MS else remaining
        Text("${seconds(timeLeft)} left")
    }
}

private fun practiceFeedback(practice: PracticeState, windowMs: Int): String = when (practice.phase) {
    PracticePhase.IDLE -> "Start an attempt when you’re ready."
    PracticePhase.FIRST -> "Waiting for the first double-pinch"
    PracticePhase.SECOND -> "First detected. Now release and double-pinch again."
    PracticePhase.COMPLETE -> practice.intervalMs?.let { "Both detected · ${seconds(it)} apart" }
        ?: "Double-pinch detected"
    PracticePhase.NO_FIRST -> "The ring reported no double-pinch on this attempt."
    PracticePhase.NO_SECOND -> "The ring reported one double-pinch on this attempt."
    PracticePhase.TOO_LATE -> "Both detected · ${seconds(requireNotNull(practice.intervalMs))} apart, past the ${seconds(windowMs.toLong())} window"
}

private fun seconds(ms: Long): String = String.format(Locale.getDefault(), "%.1f s", ms / 1_000.0)
