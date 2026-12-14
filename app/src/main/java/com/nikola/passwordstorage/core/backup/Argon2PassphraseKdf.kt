package com.nikola.passwordstorage.core.backup

import com.lambdapioneer.argon2kt.Argon2Exception
import com.nikola.passwordstorage.core.crypto.Argon2Params
import com.nikola.passwordstorage.core.crypto.PinCodec
import com.nikola.passwordstorage.core.crypto.PinKdf
import com.nikola.passwordstorage.core.crypto.SecretBytes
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

    private fun encodeUtf8(chars: CharArray): ByteBuffer {
        // UTF-8 needs at most 3 bytes per UTF-16 unit (a surrogate pair is 2 units → 4 bytes).
        val out = ByteBuffer.allocateDirect(maxOf(1, chars.size * MAX_UTF8_BYTES_PER_CHAR))
        val encoder = Charsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        val result = encoder.encode(CharBuffer.wrap(chars), out, true)
        if (result.isError) {
            PinCodec.wipe(out)
            throw IllegalArgumentException("Passphrase is not valid Unicode")
        }
        encoder.flush(out)
        out.flip()
        return out
    }

    private companion object {
        const val MAX_UTF8_BYTES_PER_CHAR = 3
    }
}
