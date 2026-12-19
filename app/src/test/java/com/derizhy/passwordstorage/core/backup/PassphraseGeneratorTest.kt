package com.derizhy.passwordstorage.core.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log2

class PassphraseGeneratorTest {

    private val generator = PassphraseGenerator()
    private val format = Regex("^[0-9A-HJKMNP-TV-Z]{4}(-[0-9A-HJKMNP-TV-Z]{4}){4}$")

    @Test fun `format is five groups of four separated by dashes`() {
        repeat(200) {
            val p = String(generator.generate())
            assertTrue(p, format.matches(p))
            assertEquals(24, p.length)
        }
    }

    @Test fun `alphabet is Crockford Base32 - no I, L, O or U`() {
        assertEquals("0123456789ABCDEFGHJKMNPQRSTVWXYZ", PassphraseGenerator.ALPHABET)
        assertEquals(32, PassphraseGenerator.ALPHABET.toSet().size)
        listOf('I', 'L', 'O', 'U').forEach { assertTrue(it !in PassphraseGenerator.ALPHABET) }
    }

    @Test fun `entropy is 100 bits - 20 symbols of 5 bits`() {
        val symbols = PassphraseGenerator.GROUPS * PassphraseGenerator.GROUP_LENGTH
        assertEquals(20, symbols)
        assertEquals(100.0, symbols * log2(PassphraseGenerator.ALPHABET.length.toDouble()), 0.0)
        assertEquals(100, PassphraseGenerator.ENTROPY_BITS)
    }

    @Test fun `every symbol of the alphabet occurs, roughly uniformly`() {
        val counts = IntArray(32)
        repeat(2_000) {
            generator.generate().filter { it != '-' }.forEach { counts[PassphraseGenerator.ALPHABET.indexOf(it)]++ }
        }
        // 40 000 symbols → 1 250 expected each; a biased modulo or missing symbol would stand out.
        counts.forEachIndexed { i, c -> assertTrue("${PassphraseGenerator.ALPHABET[i]}=$c", c in 1_000..1_500) }
    }

    @Test fun `generated passphrases meet the 12 character minimum and differ`() {
        val all = (1..50).map { String(generator.generate()) }.toSet()
        assertEquals(50, all.size)
        assertTrue(all.all { it.length >= BackupCrypto.MIN_PASSPHRASE_LENGTH })
    }
}
