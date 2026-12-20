package io.github.dadevmikey.ringmote

import io.github.dadevmikey.ringmote.ble.PinchAction
import io.github.dadevmikey.ringmote.ble.PinchInterpreter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PinchInterpreterTest {
    @Test
    fun secondPinchAfterDebounceStillCancelsSingle() = runTest {
        val actions = mutableListOf<PinchAction>()
        val interpreter = PinchInterpreter(this, 800, 1200, actions::add)
        interpreter.onPinch(currentTime)
        advanceTimeBy(1_000)
        assertEquals(emptyList<PinchAction>(), actions)
        interpreter.onPinch(currentTime)
        advanceTimeBy(2_000)
        assertEquals(listOf(PinchAction.DOUBLE), actions)
    }

    @Test
    fun secondPinchAtDeadlineIsIncluded() = runTest {
        val actions = mutableListOf<PinchAction>()
        val interpreter = PinchInterpreter(this, 800, 1200, actions::add)
        interpreter.onPinch(currentTime)
        advanceTimeBy(1_200)
        runCurrent()
        interpreter.onPinch(currentTime)
        assertEquals(listOf(PinchAction.DOUBLE), actions)
    }

    @Test
    fun isolatedPinchEmitsOnceAndResetCancelsPendingPinch() = runTest {
        val actions = mutableListOf<PinchAction>()
        val interpreter = PinchInterpreter(this, 800, 1200, actions::add)
        interpreter.onPinch(currentTime)
        advanceTimeBy(1_201)
        runCurrent()
        assertEquals(listOf(PinchAction.SINGLE), actions)
        interpreter.onPinch(currentTime)
        interpreter.reset()
        advanceTimeBy(2_000)
        assertEquals(listOf(PinchAction.SINGLE), actions)
    }

    @Test
    fun twoEventsOutsidePairingWindowRemainSeparateWithLongDebounce() = runTest {
        val actions = mutableListOf<PinchAction>()
        val interpreter = PinchInterpreter(this, 1500, 1200, actions::add)
        interpreter.onPinch(currentTime)
        advanceTimeBy(1_300)
        interpreter.onPinch(currentTime)
        assertEquals(emptyList<PinchAction>(), actions)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(listOf(PinchAction.SINGLE), actions)
        advanceTimeBy(1_300)
        runCurrent()
        assertEquals(listOf(PinchAction.SINGLE, PinchAction.SINGLE), actions)
    }
}
