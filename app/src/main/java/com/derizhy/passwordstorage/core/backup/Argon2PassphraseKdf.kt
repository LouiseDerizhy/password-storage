package com.derizhy.passwordstorage.core.backup

import com.lambdapioneer.argon2kt.Argon2Exception
import com.derizhy.passwordstorage.core.crypto.Argon2Params
import com.derizhy.passwordstorage.core.crypto.PinCodec
import com.derizhy.passwordstorage.core.crypto.PinKdf
import com.derizhy.passwordstorage.core.crypto.SecretBytes
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction

/**
 * Export key = Argon2id(passphrase as UTF-8, salt) → 32 bytes, via the same argon2kt engine as the
 * PIN. The passphrase is encoded straight into one direct buffer (no String, no intermediate heap
 * arrays) that is wiped before returning. Does not wipe the caller's [CharArray].
 */
public class Argon2PassphraseKdf(private val engine: PinKdf) : PassphraseKdf {

    override fun derive(passphrase: CharArray, salt: ByteArray, params: Argon2Params): SecretBytes {
        val encoded = encodeUtf8(passphrase)
        try {
            return engine.deriveFromBytes(encoded, salt, params)
        } catch (e: Argon2Exception) {
            if (e.message.orEmpty().contains("MEMORY_ALLOCATION_ERROR")) throw KdfMemoryException()
            throw e
        } finally {
            PinCodec.wipe(encoded)
        }
    }

    internal companion object {
        /**
         * Encodes [chars] as UTF-8 into a direct buffer whose CAPACITY is exactly the encoded length.
         * argon2kt's native code hashes the whole buffer capacity (not position..limit), so any spare
         * capacity would be hashed as trailing zero bytes and the key would no longer be
         * Argon2id(passphrase UTF-8 bytes) as v2-features.md §3 specifies. Caller must wipe the result.
         *
         * @throws IllegalArgumentException if [chars] holds an unpaired surrogate.
         */
        fun encodeUtf8(chars: CharArray): ByteBuffer {
            val out = ByteBuffer.allocateDirect(maxOf(1, utf8Length(chars)))
            val encoder = Charsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val result = encoder.encode(CharBuffer.wrap(chars), out, true)
            if (result.isError || result.isOverflow || encoder.flush(out).isOverflow) {
                PinCodec.wipe(out)
                throw IllegalArgumentException("Passphrase is not valid Unicode")
            }
            out.flip()
            return out
        }

        /** UTF-8 byte count without encoding. Unpaired surrogates count 3 (the encoder rejects them). */
        private fun utf8Length(chars: CharArray): Int {
            var n = 0
            var i = 0
            while (i < chars.size) {
                val c = chars[i]
                when {
                    c.code < 0x80 -> n += 1
                    c.code < 0x800 -> n += 2
                    c.isHighSurrogate() && i + 1 < chars.size && chars[i + 1].isLowSurrogate() -> {
                        n += 4
                        i++
                    }
                    else -> n += 3
                }
                i++
            }
            return n
        }
    }
}
