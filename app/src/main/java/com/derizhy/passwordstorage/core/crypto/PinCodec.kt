package com.derizhy.passwordstorage.core.crypto

import java.nio.ByteBuffer

/** Converts the PIN CharArray into a wipeable direct buffer without routing it through String. */
internal object PinCodec {
    const val PIN_LENGTH: Int = 8

    fun isValidPin(pin: CharArray): Boolean = pin.size == PIN_LENGTH && pin.all { it in '0'..'9' }

    /** Caller must [wipe] the returned buffer. */
    fun toDirectBuffer(pin: CharArray): ByteBuffer {
        require(isValidPin(pin)) { "PIN must be exactly $PIN_LENGTH ASCII digits" }
        val buf = ByteBuffer.allocateDirect(pin.size)
        for (c in pin) buf.put(c.code.toByte())
        buf.flip()
        return buf
    }

    /**
     * Zeroes the whole buffer, [ByteBuffer.capacity] included. Absolute put() is bounded by the
     * LIMIT, not the capacity, so the limit is reset first: a flipped buffer (limit < capacity)
     * would otherwise throw IndexOutOfBoundsException halfway through the wipe.
     */
    fun wipe(buf: ByteBuffer) {
        buf.clear()
        for (i in 0 until buf.capacity()) buf.put(i, 0)
    }
}
