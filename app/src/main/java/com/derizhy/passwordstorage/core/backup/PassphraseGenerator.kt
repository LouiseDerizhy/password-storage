package com.derizhy.passwordstorage.core.backup

import java.security.SecureRandom

/**
 * Generated export passphrase (security.md §6): 5 groups × 4 Crockford Base32 symbols,
 * `XXXX-XXXX-XXXX-XXXX-XXXX`, 20 × 5 = 100 bits from [SecureRandom]. Crockford's alphabet has no
 * I, L, O or U, so it is easy to write down and read back.
 */
public class PassphraseGenerator(private val random: SecureRandom = SecureRandom()) {

    /** A fresh passphrase. The caller owns the array and must wipe it. */
    public fun generate(): CharArray {
        val out = CharArray(GROUPS * GROUP_LENGTH + GROUPS - 1)
        var i = 0
        repeat(GROUPS) { group ->
            if (group > 0) out[i++] = SEPARATOR
            repeat(GROUP_LENGTH) {
                // nextInt(32) is uniform (no modulo bias).
                out[i++] = ALPHABET[random.nextInt(ALPHABET.length)]
            }
        }
        return out
    }

    public companion object {
        public const val ALPHABET: String = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        public const val GROUPS: Int = 5
        public const val GROUP_LENGTH: Int = 4
        public const val SEPARATOR: Char = '-'
        public const val ENTROPY_BITS: Int = GROUPS * GROUP_LENGTH * 5
    }
}
