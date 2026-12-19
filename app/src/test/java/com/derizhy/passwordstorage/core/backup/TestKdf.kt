package com.derizhy.passwordstorage.core.backup

import com.derizhy.passwordstorage.core.crypto.Argon2Params
import com.derizhy.passwordstorage.core.crypto.SecretBytes
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * TEST ONLY stand-in for Argon2id (argon2kt is a native Android library and cannot run on the JVM).
 * Real Argon2 is covered by BackupRoundTripInstrumentedTest.
 *
 * Deliberately ignores [Argon2Params]: the key depends only on passphrase + salt, so a test that
 * changes iterations/memory in the header proves the AAD binding, not a key change.
 */
internal class TestKdf(private val maxMemoryKiB: Int = Int.MAX_VALUE) : PassphraseKdf {
    val paramsSeen = mutableListOf<Argon2Params>()
    val keysIssued = mutableListOf<SecretBytes>()
    var calls = 0

    override fun derive(passphrase: CharArray, salt: ByteArray, params: Argon2Params): SecretBytes {
        calls++
        paramsSeen += params
        if (params.memoryKiB > maxMemoryKiB) throw KdfMemoryException()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(salt, "HmacSHA256"))
        val pass = String(passphrase).toByteArray(Charsets.UTF_8)
        return SecretBytes(mac.doFinal(pass)).also { keysIssued += it }
    }
}
