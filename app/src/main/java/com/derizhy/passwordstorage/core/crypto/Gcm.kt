package com.derizhy.passwordstorage.core.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM via javax.crypto (security.md §1). 12-byte random IV per encryption, 128-bit tag.
 * Keystore keys generate their own IV (randomized encryption required); for in-memory
 * SecretKeySpec keys (KEK_pin) a fresh IV comes from SecureRandom. IVs are never reused.
 */
internal object Gcm {
    const val TRANSFORM: String = "AES/GCM/NoPadding"
    const val IV_BYTES: Int = 12
    const val TAG_BITS: Int = 128
    private const val TAG_BYTES = TAG_BITS / 8

    private val random = SecureRandom()

    /** Ciphertext with its IV. Not secret. Serialized as iv ‖ ct. */
    class Box(val iv: ByteArray, val ct: ByteArray) {
        init {
            require(iv.size == IV_BYTES) { "GCM IV must be $IV_BYTES bytes" }
            require(ct.size >= TAG_BYTES) { "GCM ciphertext shorter than tag" }
        }

        fun toBytes(): ByteArray = iv + ct

        companion object {
            fun fromBytes(bytes: ByteArray): Box {
                require(bytes.size >= IV_BYTES + TAG_BYTES) { "Malformed GCM box" }
                return Box(bytes.copyOfRange(0, IV_BYTES), bytes.copyOfRange(IV_BYTES, bytes.size))
            }
        }
    }

    fun seal(key: SecretKey, plain: ByteArray, aad: ByteArray): Box = sealWith(encryptCipher(key), plain, aad)

    fun open(key: SecretKey, box: Box, aad: ByteArray): ByteArray =
        openWith(decryptCipher(key, box.iv), box.ct, aad)

    /** Encrypt-mode cipher; for Keystore keys the provider picks the IV. */
    fun encryptCipher(key: SecretKey): Cipher = Cipher.getInstance(TRANSFORM).apply {
        if (key is SecretKeySpec) {
            val iv = ByteArray(IV_BYTES).also(random::nextBytes)
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        } else {
            init(Cipher.ENCRYPT_MODE, key)
        }
    }

    fun decryptCipher(key: SecretKey, iv: ByteArray): Cipher = Cipher.getInstance(TRANSFORM).apply {
        init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
    }

    /** Completes an already-initialized (possibly biometric-authorized) encrypt cipher. */
    fun sealWith(cipher: Cipher, plain: ByteArray, aad: ByteArray): Box {
        cipher.updateAAD(aad)
        val ct = cipher.doFinal(plain)
        return Box(cipher.iv, ct)
    }

    /** Throws AEADBadTagException if the key, IV, AAD or ciphertext is wrong. */
    fun openWith(cipher: Cipher, ct: ByteArray, aad: ByteArray): ByteArray {
        cipher.updateAAD(aad)
        return cipher.doFinal(ct)
    }
}
