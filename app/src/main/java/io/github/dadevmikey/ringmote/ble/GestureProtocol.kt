package io.github.dadevmikey.ringmote.ble

import java.util.UUID

data class RingBattery(val percentage: Int, val charging: Boolean?)

internal object GestureProtocol {
    val service = UUID.fromString("00001b1b-0000-1000-8000-00805f9b34fb")
    val receive = UUID.fromString("797ae4e9-2e58-4fe8-b48d-b5c79599fb9b")
    val transmit = UUID.fromString("63e30bad-4206-4596-839f-e47cbf7a4b5d")
    val configuration = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    enum class Message { PINCH, ENABLED, REJECTED, DISABLED, OTHER }

    fun command(enabled: Boolean) = byteArrayOf(0x16, 0x16, if (enabled) 0x00 else 0x01)

    // Ring Manager's battery-info read uses SID 2. SID 3 is a separate sync-status write.
    fun batteryRequest() = byteArrayOf(0x0b, 0x0b, 0x02)

    fun batteryStatus(value: ByteArray): RingBattery? {
        if (value.size < 5 || (value.size - 3) % 2 != 0 ||
            value[0] != 0x0b.toByte() || value[1] != 0x0b.toByte() ||
            (value[2].toInt() and 0xbf) != 0x02
        ) return null

        var percentage: Int? = null
        var charging: Boolean? = null
        for (index in 3 until value.size step 2) {
            val parameter = value[index + 1].toInt() and 0xff
            when (value[index].toInt()) {
                5 -> percentage = parameter.takeIf { it in 0..100 }
                6 -> charging = when (parameter) {
                    0 -> false
                    1 -> true
                    else -> null
                }
            }
        }
        return percentage?.let { RingBattery(it, charging) }
    }

    fun decode(value: ByteArray): Message {
        if (value.size < 3 || value[0] != 0x16.toByte() || value[1] != 0x16.toByte()) {
            return Message.OTHER
        }
        return when (value[2].toInt()) {
            0x02 -> Message.PINCH
            0x40 -> when (value.getOrNull(4)?.toInt()) {
                1 -> Message.ENABLED
                0 -> Message.REJECTED
                else -> Message.OTHER
            }
            0x01 -> if (value.size == 3) Message.DISABLED else Message.OTHER
            0x41 -> if (value.getOrNull(4)?.toInt() == 1) Message.DISABLED else Message.OTHER
            else -> Message.OTHER
        }
    }
}
