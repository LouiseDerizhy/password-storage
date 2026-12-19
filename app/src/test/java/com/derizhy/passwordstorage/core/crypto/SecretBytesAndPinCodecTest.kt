package com.derizhy.passwordstorage.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretBytesAndPinCodecTest {

    @Test fun `wipe zeroes the backing array in place and drops the reference`() {
        val raw = ByteArray(32) { (it + 1).toByte() }
        val s = SecretBytes(raw)
        val view = s.bytes()
        s.wipe()
        assertTrue(s.isWiped)
        assertTrue(view.all { it == 0.toByte() })
        assertTrue(raw.all { it == 0.toByte() })
    }

    @Test(expected = IllegalStateException::class)
    fun `bytes after wipe throws`() {
        SecretBytes(ByteArray(4)).apply { wipe() }.bytes()
    }

    @Test fun `use wipes on close`() {
        val raw = byteArrayOf(1, 2, 3)
        SecretBytes(raw).use { }
        assertArrayEquals(byteArrayOf(0, 0, 0), raw)
    }

    @Test fun `copy is independent of the original`() {
        val s = SecretBytes(byteArrayOf(7, 8))
        val copy = s.copyBytes()
        s.wipe()
        assertArrayEquals(byteArrayOf(7, 8), copy)
    }

    @Test fun `toString is redacted`() {
        assertEquals("SecretBytes(<redacted>)", SecretBytes(byteArrayOf(42)).toString())
    }

    @Test fun `pin must be exactly 8 ascii digits`() {
        assertTrue(PinCodec.isValidPin("01234567".toCharArray()))
        listOf("1234567", "123456789", "1234567a", "1234 567", "١٢٣٤٥٦٧٨", "").forEach {
            assertFalse(it, PinCodec.isValidPin(it.toCharArray()))
        }
    }

    @Test fun `pin buffer holds ascii digits and is wiped`() {
        val buf = PinCodec.toDirectBuffer("90123456".toCharArray())
        assertTrue(buf.isDirect)
        val out = ByteArray(8).also { buf.duplicate().get(it) }
        assertArrayEquals("90123456".toByteArray(Charsets.US_ASCII), out)
        PinCodec.wipe(buf)
        for (i in 0 until buf.capacity()) assertEquals(0.toByte(), buf.get(i))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `invalid pin is rejected before any buffer is made`() {
        PinCodec.toDirectBuffer("12".toCharArray())
    }

    // Regression: export failed on every device because wipe() of a flipped buffer (limit <
    // capacity) threw IndexOutOfBoundsException from the absolute put().
    @Test fun `wipe zeroes the whole capacity of a flipped buffer`() {
        val buf = java.nio.ByteBuffer.allocateDirect(16)
        repeat(16) { buf.put((it + 1).toByte()) }
        buf.position(5)
        buf.flip() // limit = 5, capacity = 16
        PinCodec.wipe(buf)
        assertEquals(16, buf.limit())
        assertEquals(0, buf.position())
        for (i in 0 until 16) assertEquals(0.toByte(), buf.get(i))
    }
}
