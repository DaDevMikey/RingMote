package io.github.dadevmikey.ringmote.ble

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class PinchAction { SINGLE, DOUBLE }

/** Call from one dispatcher. The single stays pending until the entire pairing window closes. */
class PinchInterpreter(
    private val scope: CoroutineScope,
    debounceMs: Int,
    private val doubleWindowMs: Int,
    private val emit: (PinchAction) -> Unit
) {
    private class Pending(val timestamp: Long) {
        lateinit var timer: Job
    }

    private val singleDelayMs = maxOf(debounceMs, doubleWindowMs + 1)
    private val singles = mutableSetOf<Pending>()
    private var candidate: Pending? = null

    fun onPinch(now: Long) {
        val first = candidate
        if (first != null && now - first.timestamp <= doubleWindowMs) {
            candidate = null
            first.timer.cancel()
            singles.remove(first)
            emit(PinchAction.DOUBLE)
            return
        }

        val pending = Pending(now)
        candidate = pending
        singles.add(pending)
        pending.timer = scope.launch {
            delay(singleDelayMs.toLong())
            if (candidate === pending) candidate = null
            singles.remove(pending)
            emit(PinchAction.SINGLE)
        }
    }

    fun reset() {
        singles.forEach { it.timer.cancel() }
        singles.clear()
        candidate = null
    }
}
