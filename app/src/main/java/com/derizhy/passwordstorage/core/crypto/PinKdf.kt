package com.derizhy.passwordstorage.core.crypto

import android.os.SystemClock
import com.lambdapioneer.argon2kt.Argon2Exception
import com.lambdapioneer.argon2kt.Argon2Kt
import com.lambdapioneer.argon2kt.Argon2Mode
import com.lambdapioneer.argon2kt.Argon2Version
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * KEK_pin = Argon2id(PIN, salt_pin) → 32 bytes (security.md §1).
 * Blocking and CPU/memory heavy: call only from Dispatchers.Default (DekVault does).
 */
public class PinKdf {
    // Loading the native library does disk I/O, so it happens lazily off the main thread.
    private val argon2 by lazy { Argon2Kt() }

    /** Derives KEK_pin. Does not wipe [pin]; the caller owns it. Caller must wipe the result. */
    public fun derive(pin: CharArray, salt: ByteArray, params: Argon2Params): SecretBytes {
        val pinBuf = PinCodec.toDirectBuffer(pin)
        try {
            return deriveRaw(pinBuf, salt, params)
        } finally {
            PinCodec.wipe(pinBuf)
        }
    }

    /** Benchmarks this device with a throwaway random input and returns params to store. */
    public fun calibrate(): Argon2Params {
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val dummy = ByteBuffer.allocateDirect(PinCodec.PIN_LENGTH)
        dummy.put(ByteArray(PinCodec.PIN_LENGTH).also(random::nextBytes)).flip()
        try {
            // Warm-up: load the native library and fault in code before timing.
            deriveRaw(dummy, salt, Argon2Params(memoryKiB = 1024, iterations = 1, parallelism = 1)).wipe()
            return Argon2Calibrator { params ->
                val start = SystemClock.elapsedRealtime()
                try {
                    deriveRaw(dummy, salt, params).wipe()
                    SystemClock.elapsedRealtime() - start
                } catch (e: Argon2Exception) {
                    // argon2kt reports e.g. "ARGON2_MEMORY_ALLOCATION_ERROR (-22)".
                    if (e.message.orEmpty().contains("MEMORY_ALLOCATION_ERROR")) null else throw e
                }
            }.calibrate()
        } finally {
            PinCodec.wipe(dummy)
        }
    }

    /**
     * Argon2id over already-encoded bytes (the export passphrase). Does not wipe [password].
     * @throws Argon2Exception e.g. "ARGON2_MEMORY_ALLOCATION_ERROR" when [params] do not fit in memory.
     */
    internal fun deriveFromBytes(password: ByteBuffer, salt: ByteArray, params: Argon2Params): SecretBytes =
        deriveRaw(password, salt, params)

    private fun deriveRaw(password: ByteBuffer, salt: ByteArray, params: Argon2Params): SecretBytes {
        require(salt.size == SALT_BYTES) { "salt_pin must be $SALT_BYTES bytes" }
        val saltBuf = ByteBuffer.allocateDirect(salt.size).put(salt).also { it.flip() }
        password.rewind()
        val result = argon2.hash(
            mode = Argon2Mode.ARGON2_ID,
            password = password,
            salt = saltBuf,
            tCostInIterations = params.iterations,
            mCostInKibibyte = params.memoryKiB,
            parallelism = params.parallelism,
            hashLengthInBytes = KEY_BYTES,
            version = Argon2Version.V13,
        )
        try {
            val raw = result.rawHash
            raw.rewind()
            val out = ByteArray(KEY_BYTES)
            raw.get(out)
            return SecretBytes(out)
        } finally {
            // The encoded output embeds the hash too: wipe both native buffers.
            PinCodec.wipe(result.rawHash)
            PinCodec.wipe(result.encodedOutput)
        }
    }

    public companion object {
        public const val SALT_BYTES: Int = 16
        public const val KEY_BYTES: Int = 32
    }
}
