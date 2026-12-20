package io.github.dadevmikey.ringmote.ble

const val PRACTICE_LATE_OBSERVATION_MS = 2_000L

enum class PracticePhase {
    IDLE, FIRST, SECOND, COMPLETE, NO_FIRST, NO_SECOND, TOO_LATE
}

data class PracticeState(
    val goal: PinchAction = PinchAction.SINGLE,
    val phase: PracticePhase = PracticePhase.IDLE,
    val deadline: Long? = null,
    val intervalMs: Long? = null,
    val completed: Int = 0,
    val successful: Int = 0
)

/** Scores only ring notifications. An observation after the target window helps diagnose timing. */
class PinchPractice(private val pairingWindowMs: Int) {
    var state = PracticeState()
        private set
    private var startedAt = 0L
    private var firstAt = 0L

    fun begin(goal: PinchAction, now: Long) {
        startedAt = now
        state = state.copy(goal = goal, phase = PracticePhase.FIRST, deadline = now + 8_000, intervalMs = null)
    }

    fun record(now: Long) {
        if (now < startedAt) return
        expire(now)
        when (state.phase) {
            PracticePhase.FIRST -> {
                if (state.goal == PinchAction.SINGLE) finish(PracticePhase.COMPLETE)
                else {
                    firstAt = now
                    state = state.copy(phase = PracticePhase.SECOND, deadline = now + pairingWindowMs + PRACTICE_LATE_OBSERVATION_MS)
                }
            }
            PracticePhase.SECOND -> {
                val gap = now - firstAt
                val result = if (gap <= pairingWindowMs) PracticePhase.COMPLETE else PracticePhase.TOO_LATE
                finish(result, gap)
            }
            else -> Unit
        }
    }

    fun expire(now: Long) {
        val deadline = state.deadline ?: return
        if (now <= deadline) return
        finish(if (state.phase == PracticePhase.FIRST) PracticePhase.NO_FIRST else PracticePhase.NO_SECOND)
    }

    private fun finish(result: PracticePhase, interval: Long? = null) {
        state = state.copy(
            phase = result, deadline = null, intervalMs = interval,
            completed = state.completed + 1,
            successful = state.successful + if (result == PracticePhase.COMPLETE) 1 else 0
        )
    }
}
