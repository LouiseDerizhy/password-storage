package com.derizhy.passwordstorage.data.db

/**
 * Builds SQLCipher's raw-key literal `x'<64 hex chars>'` as ASCII bytes, never as a String.
 *
 * The DEK is already 256 uniformly random bits, so the raw-key form is used: SQLCipher then uses it
 * directly as the AES-256 database key instead of running PBKDF2 (256k iterations) over a passphrase,
 * which would only add unlock latency. The caller must wipe the returned array.
 */
internal object SqlCipherKey {
    private const val DEK_BYTES = 32
    private val HEX = "0123456789abcdef".toByteArray(Charsets.US_ASCII)

    fun rawKeyLiteral(dek: ByteArray): ByteArray {
        require(dek.size == DEK_BYTES) { "DEK must be $DEK_BYTES bytes" }
        val out = ByteArray(3 + DEK_BYTES * 2)
        out[0] = 'x'.code.toByte()
        out[1] = '\''.code.toByte()
        for (i in dek.indices) {
            val v = dek[i].toInt() and 0xff
            out[2 + i * 2] = HEX[v ushr 4]
            out[3 + i * 2] = HEX[v and 0x0f]
        }
        out[out.size - 1] = '\''.code.toByte()
        return out
    }
}
