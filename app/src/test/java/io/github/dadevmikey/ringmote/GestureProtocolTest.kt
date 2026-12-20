package io.github.dadevmikey.ringmote

import io.github.dadevmikey.ringmote.ble.GestureProtocol
import io.github.dadevmikey.ringmote.ble.GestureProtocol.Message
import io.github.dadevmikey.ringmote.ble.RingBattery
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GestureProtocolTest {
    @Test
    fun sendsChannelCommands() {
        assertArrayEquals(byteArrayOf(0x16, 0x16, 0x00), GestureProtocol.command(true))
        assertArrayEquals(byteArrayOf(0x16, 0x16, 0x01), GestureProtocol.command(false))
    }

    @Test
    fun recognizesGestureWithAndWithoutCounter() {
        assertEquals(Message.PINCH, GestureProtocol.decode(byteArrayOf(0x16, 0x16, 2)))
        assertEquals(Message.PINCH, GestureProtocol.decode(byteArrayOf(0x16, 0x16, 2, 8, 0, 0, 0)))
    }

    @Test
    fun differentiatesAcknowledgementsAndIgnoresUnrelatedData() {
        assertEquals(Message.ENABLED, GestureProtocol.decode(byteArrayOf(0x16, 0x16, 0x40, 0, 1)))
        assertEquals(Message.REJECTED, GestureProtocol.decode(byteArrayOf(0x16, 0x16, 0x40, 0, 0)))
        assertEquals(Message.DISABLED, GestureProtocol.decode(byteArrayOf(0x16, 0x16, 0x41, 0, 1)))
        assertEquals(Message.OTHER, GestureProtocol.decode(byteArrayOf(0x0b, 0x0b, 2)))
        assertEquals(Message.OTHER, GestureProtocol.decode(byteArrayOf(0x16, 0x16)))
    }
    @Test
    fun readsRingBatteryWithoutConfusingTheCradleLevel() {
        assertArrayEquals(byteArrayOf(0x0b, 0x0b, 0x02), GestureProtocol.batteryRequest())
        assertEquals(
            RingBattery(63, false),
            GestureProtocol.batteryStatus(byteArrayOf(0x0b, 0x0b, 0x42, 6, 0, 5, 63, 7, -1, 8, -1))
        )
        assertEquals(
            RingBattery(0, true),
            GestureProtocol.batteryStatus(byteArrayOf(0x0b, 0x0b, 2, 7, 85, 5, 0, 6, 1))
        )
    }

    @Test
    fun rejectsInvalidOrUnrelatedBatteryFrames() {
        assertNull(GestureProtocol.batteryStatus(byteArrayOf(0x0b, 0x0b, 0x42, 7, 85)))
        assertNull(GestureProtocol.batteryStatus(byteArrayOf(0x0b, 0x0b, 0x42, 5, -1)))
        assertNull(GestureProtocol.batteryStatus(byteArrayOf(0x0b, 0x0b, 0x42, 5, 101)))
        assertNull(GestureProtocol.batteryStatus(byteArrayOf(0x0b, 0x0b, 0x42, 5, 50, 6)))
        assertNull(GestureProtocol.batteryStatus(byteArrayOf(0x0b, 0x0b, 0x82.toByte(), 5, 50)))
        assertNull(GestureProtocol.batteryStatus(byteArrayOf(0x16, 0x16, 2, 5, 50)))
    }

}
