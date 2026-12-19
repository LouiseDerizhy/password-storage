package com.derizhy.passwordstorage.core.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * argon2kt hashes the whole direct-buffer capacity, so the encoded passphrase buffer must be exactly
 * the UTF-8 bytes: no spare capacity (it would be hashed as trailing zeros).
 */
class Argon2PassphraseKdfEncodingTest {

    private fun encoded(text: String): ByteArray {
        val buf = Argon2PassphraseKdf.encodeUtf8(text.toCharArray())
        assertEquals("capacity must equal limit", buf.capacity(), buf.limit())
        return ByteArray(buf.limit()).also { buf.get(it) }
    }

    @Test fun `ascii passphrase is exactly its bytes`() {
        assertArrayEquals("TRUE-HORSE-BATT-ERY0-STPL".toByteArray(Charsets.UTF_8), encoded("TRUE-HORSE-BATT-ERY0-STPL"))
    }

    @Test fun `two and three byte characters are exact`() {
        val text = "Čačak-šifra-€uro-日本語"
        assertArrayEquals(text.toByteArray(Charsets.UTF_8), encoded(text))
    }

    @Test fun `surrogate pairs are exact`() {
        val text = "passphrase-🔒-🔑"
        assertArrayEquals(text.toByteArray(Charsets.UTF_8), encoded(text))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `unpaired surrogate is rejected`() {
        Argon2PassphraseKdf.encodeUtf8("abcdefghijkl\uD83D".toCharArray())
    }
}
