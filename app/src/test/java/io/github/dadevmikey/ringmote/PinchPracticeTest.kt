package io.github.dadevmikey.ringmote

import io.github.dadevmikey.ringmote.ble.PinchAction
import io.github.dadevmikey.ringmote.ble.PinchPractice
import io.github.dadevmikey.ringmote.ble.PracticePhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PinchPracticeTest {
    @Test
    fun oneGestureCompletesOnceAndIgnoresNotificationsBeforeStart() {
        val practice = PinchPractice(3_000)
        practice.begin(PinchAction.SINGLE, 1_000)
        practice.record(999)
        assertEquals(PracticePhase.FIRST, practice.state.phase)
        practice.record(1_100)
        practice.record(1_900)
        assertEquals(PracticePhase.COMPLETE, practice.state.phase)
        assertEquals(1, practice.state.successful)
        assertEquals(1, practice.state.completed)
        assertNull(practice.state.deadline)
    }

    @Test
    fun pairAtConfiguredBoundarySucceedsAndReportsTheInterval() {
        val practice = PinchPractice(3_000)
        practice.begin(PinchAction.DOUBLE, 0)
        practice.record(500)
        assertEquals(PracticePhase.SECOND, practice.state.phase)
        practice.record(3_500)
        assertEquals(PracticePhase.COMPLETE, practice.state.phase)
        assertEquals(3_000L, practice.state.intervalMs)
        assertEquals(1, practice.state.successful)
    }

    @Test
    fun lateSecondGestureIsDifferentFromMissingSecondGesture() {
        val practice = PinchPractice(3_000)
        practice.begin(PinchAction.DOUBLE, 0)
        practice.record(500)
        practice.record(3_900)
        assertEquals(PracticePhase.TOO_LATE, practice.state.phase)
        assertEquals(3_400L, practice.state.intervalMs)
        practice.begin(PinchAction.DOUBLE, 6_000)
        practice.record(6_750)
        practice.expire(11_750)
        assertEquals(PracticePhase.SECOND, practice.state.phase)
        practice.expire(11_751)
        assertEquals(PracticePhase.NO_SECOND, practice.state.phase)
        assertEquals(2, practice.state.completed)
        assertEquals(0, practice.state.successful)
    }

    @Test
    fun missingFirstDoesNotBecomeASecondGestureAttempt() {
        val practice = PinchPractice(3_000)
        practice.begin(PinchAction.DOUBLE, 0)
        practice.record(8_001)
        assertEquals(PracticePhase.NO_FIRST, practice.state.phase)
        assertNull(practice.state.deadline)
        assertEquals(1, practice.state.completed)
    }
}
