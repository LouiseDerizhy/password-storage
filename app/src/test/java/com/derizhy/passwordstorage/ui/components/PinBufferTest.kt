package com.derizhy.passwordstorage.ui.components

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinBufferTest {

    private fun filled(pin: String) = PinBuffer().apply { pin.forEach { append(it - '0') } }

    @Test fun `append reports full only on the 8th digit`() {
        val b = PinBuffer()
        repeat(7) { assertFalse(b.append(it)) }
        assertTrue(b.append(7))
        assertEquals(8, b.count)
    }

    @Test fun `append when full is ignored`() {
        val b = filled("12345678")
        assertTrue(b.append(9))
        assertArrayEquals("12345678".toCharArray(), b.take())
    }

    @Test fun `backspace removes the last digit and is a no-op when empty`() {
        val b = PinBuffer()
        b.backspace()
        assertEquals(0, b.count)
        b.append(1); b.append(2)
        b.backspace()
        assertEquals(1, b.count)
        repeat(7) { b.append(3) }
        assertArrayEquals("13333333".toCharArray(), b.take())
    }

    @Test fun `take returns a copy and empties the buffer`() {
        val b = filled("00000001")
        val pin = b.take()
        assertArrayEquals("00000001".toCharArray(), pin)
        assertEquals(0, b.count)
        pin.fill('x') // caller owns the copy
        repeat(8) { b.append(5) }
        assertArrayEquals("55555555".toCharArray(), b.take())
    }

    @Test(expected = IllegalStateException::class)
    fun `take on an incomplete PIN fails`() {
        filled("123").take()
    }

    @Test(expected = IllegalArgumentException::class)
    fun `non-digit is rejected`() {
        PinBuffer().append(10)
    }

    @Test fun `toString never reveals digits`() {
        assertEquals("PinBuffer(count=3)", filled("987").toString())
    }
}
