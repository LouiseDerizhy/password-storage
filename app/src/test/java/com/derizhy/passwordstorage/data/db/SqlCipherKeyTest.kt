package com.derizhy.passwordstorage.data.db

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SqlCipherKeyTest {

    private fun ascii(b: ByteArray) = String(b, Charsets.US_ASCII)

    @Test fun `raw key literal is x-quote 64 lowercase hex quote`() {
        val dek = ByteArray(32) { it.toByte() }
        val lit = SqlCipherKey.rawKeyLiteral(dek)
        assertEquals(67, lit.size)
        assertEquals(
            "x'000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f'",
            ascii(lit),
        )
    }

    @Test fun `high bytes are encoded unsigned`() {
        val lit = SqlCipherKey.rawKeyLiteral(ByteArray(32) { 0xff.toByte() })
        assertEquals("x'" + "ff".repeat(32) + "'", ascii(lit))
    }

    @Test fun `does not modify the dek`() {
        val dek = ByteArray(32) { (it * 7).toByte() }
        val copy = dek.copyOf()
        SqlCipherKey.rawKeyLiteral(dek)
        assertEquals(copy.toList(), dek.toList())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `rejects keys that are not 32 bytes`() {
        SqlCipherKey.rawKeyLiteral(ByteArray(16))
    }

    @Test fun `entity toString never contains the password`() {
        val e = EntryEntity(1, "Google", "u", null, null, "hunter2-SECRET", 0, 0)
        assertFalse(e.toString().contains("hunter2-SECRET"))
    }
}
