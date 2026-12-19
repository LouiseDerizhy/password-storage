package com.derizhy.passwordstorage.core.crypto

import com.derizhy.passwordstorage.core.security.VaultKeyAccess
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

public sealed interface PinUnlockResult {
    /** Caller owns the DEK and must wipe it on lock. */
    public class Success(public val dek: SecretBytes) : PinUnlockResult

    /** Inner GCM tag check failed: the PIN is wrong. The only result that counts as a failed attempt. */
    public class WrongPin(public val cause: AEADBadTagException) : PinUnlockResult

    public data object NotSetUp : PinUnlockResult

    /**
     * The outer device_wrap layer could not be opened (Keystore key missing/broken, or stored data
     * corrupted). NOT a wrong PIN; the vault cannot be decrypted on this device.
     */
    public class KeystoreFailure(public val cause: Throwable) : PinUnlockResult
}

public sealed interface PinChangeResult {
    /** wrapped_pin now opens with the new PIN only. The DEK (and wrapped_bio) did not change. */
    public data object Success : PinChangeResult

    /** The current PIN is wrong (inner GCM tag check). Nothing was written. */
    public class WrongPin(public val cause: AEADBadTagException) : PinChangeResult

    public data object NotSetUp : PinChangeResult

    /** The outer device_wrap layer could not be opened. Nothing was written. */
    public class KeystoreFailure(public val cause: Throwable) : PinChangeResult
}

public sealed interface BiometricCipherResult {
    /** Wrap in BiometricPrompt.CryptoObject; usable after successful strong-biometric auth. */
    public class Ready(public val cipher: Cipher) : BiometricCipherResult

    public data object NotEnabled : BiometricCipherResult

    /** bio_wrap was invalidated or lost. Biometric has been disabled; use the PIN, offer to re-enable. */
    public data object Invalidated : BiometricCipherResult

    /** Cannot enroll now (no secure lock screen, no strong biometric enrolled, Keystore error). */
    public class Unavailable(public val cause: Throwable) : BiometricCipherResult
}

public sealed interface BiometricUnlockResult {
    public class Success(public val dek: SecretBytes) : BiometricUnlockResult
    public data object NotEnabled : BiometricUnlockResult
    public class Failed(public val cause: Throwable) : BiometricUnlockResult
}

/** Biometric-path operations the UI needs (implemented by [DekVault]; faked in ViewModel tests). */
public interface BiometricKeys {
    public suspend fun isBiometricEnabled(): Boolean
    public suspend fun biometricEnrollmentCipher(): BiometricCipherResult
    public suspend fun biometricUnlockCipher(): BiometricCipherResult
    public suspend fun disableBiometric()
}

/**
 * Owns the key hierarchy of security.md §1:
 *
 *   DEK (32 random bytes) ── PIN path:  outer = GCM(device_wrap, GCM(Argon2id(PIN, salt), DEK))
 *                         └─ bio path:  GCM(bio_wrap, DEK)   (opt-in)
 *
 * The PIN is never stored. Every `pin: CharArray` passed in is wiped before the call returns.
 * All work runs on [dispatcher] (Default), never on main.
 */
public class DekVault internal constructor(
    private val keys: KeyManager,
    private val kdf: PinKdf,
    private val store: VaultKeyStore,
    private val bioCiphers: BiometricCipherProvider = BiometricCipherProvider(keys),
    private val calibrate: () -> Argon2Params = kdf::calibrate,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val random: SecureRandom = SecureRandom(),
) : VaultKeyAccess, BiometricKeys {

    override suspend fun isSetUp(): Boolean = withContext(dispatcher) { store.readPinWrap() != null }

    override suspend fun isBiometricEnabled(): Boolean = withContext(dispatcher) { store.readBioWrap() != null }

    /**
     * First launch: generates the DEK, calibrates Argon2id, wraps and persists. Returns the DEK
     * (vault is unlocked; caller owns and must wipe it). Refuses to run if a vault already exists,
     * because overwriting wrapped_pin would make the existing data unrecoverable.
     */
    override suspend fun setupWithPin(pin: CharArray): SecretBytes = withContext(dispatcher) {
        try {
            require(PinCodec.isValidPin(pin)) { "PIN must be exactly ${PinCodec.PIN_LENGTH} digits" }
            check(store.readPinWrap() == null) { "Vault is already set up" }
            val params = calibrate()
            val salt = ByteArray(PinKdf.SALT_BYTES).also(random::nextBytes)
            val dek = SecretBytes(ByteArray(DEK_BYTES).also(random::nextBytes))
            try {
                val outer = sealPinWrap(pin, salt, params, dek)
                store.writePinWrap(StoredPinWrap(salt, params, outer))
                dek
            } catch (t: Throwable) {
                dek.wipe()
                throw t
            }
        } finally {
            pin.fill('\u0000')
        }
    }

    override suspend fun unlockWithPin(pin: CharArray): PinUnlockResult = withContext(dispatcher) {
        try {
            unlockWithPinInternal(pin)
        } finally {
            pin.fill('\u0000')
        }
    }

    private suspend fun unlockWithPinInternal(pin: CharArray): PinUnlockResult {
        require(PinCodec.isValidPin(pin)) { "PIN must be exactly ${PinCodec.PIN_LENGTH} digits" }
        return when (val read = readPinWrap()) {
            is StoredRead.Found -> openWithPin(pin, read.wrap)
            is StoredRead.Failed -> read.result
        }
    }

    /**
     * v2-features.md §1. Verifies [current] by actually unwrapping the DEK (GCM tag check), then
     * re-wraps the SAME DEK under [new] with a fresh salt and the stored Argon2 params:
     *
     *   KEK' = Argon2id(new, salt')   inner' = GCM(KEK', DEK)   wrapped_pin' = GCM(device_wrap, inner')
     *
     * The DB is not re-encrypted and wrapped_bio stays valid. The new salt, params, IV and ciphertext
     * are persisted in one atomic DataStore edit ([VaultKeyStore.writePinWrap]); anything thrown
     * before that commit leaves the old wrap, and so the old PIN, in place. Both PIN arrays, the
     * unwrapped DEK and the KEKs are wiped on every path.
     */
    override suspend fun changePin(current: CharArray, new: CharArray): PinChangeResult = withContext(dispatcher) {
        try {
            require(PinCodec.isValidPin(current) && PinCodec.isValidPin(new)) {
                "PIN must be exactly ${PinCodec.PIN_LENGTH} digits"
            }
            val wrap = when (val read = readPinWrap()) {
                is StoredRead.Found -> read.wrap
                is StoredRead.Failed -> return@withContext read.result.toChangeResult()
            }
            when (val opened = openWithPin(current, wrap)) {
                is PinUnlockResult.Success -> opened.dek.use { dek ->
                    val salt = ByteArray(PinKdf.SALT_BYTES).also(random::nextBytes)
                    val outer = sealPinWrap(new, salt, wrap.params, dek)
                    store.writePinWrap(StoredPinWrap(salt, wrap.params, outer))
                    PinChangeResult.Success
                }
                else -> opened.toChangeResult()
            }
        } finally {
            current.fill('\u0000')
            new.fill('\u0000')
        }
    }

    private sealed interface StoredRead {
        class Found(val wrap: StoredPinWrap) : StoredRead
        class Failed(val result: PinUnlockResult) : StoredRead
    }

    private suspend fun readPinWrap(): StoredRead = try {
        store.readPinWrap()?.let { StoredRead.Found(it) } ?: StoredRead.Failed(PinUnlockResult.NotSetUp)
    } catch (e: IllegalStateException) {
        StoredRead.Failed(PinUnlockResult.KeystoreFailure(e))
    } catch (e: IllegalArgumentException) {
        StoredRead.Failed(PinUnlockResult.KeystoreFailure(e))
    }

    /** Opens both layers of [stored] with [pin]. Does not wipe [pin]; the caller does. */
    private fun openWithPin(pin: CharArray, stored: StoredPinWrap): PinUnlockResult {
        // Outer layer first: failure here is a device/Keystore problem, never a wrong PIN.
        val inner = try {
            val deviceKey = keys.getDeviceWrapKey()
                ?: return PinUnlockResult.KeystoreFailure(IllegalStateException("device_wrap key missing"))
            Gcm.Box.fromBytes(Gcm.open(deviceKey, stored.outer, AAD_PIN_OUTER))
        } catch (e: GeneralSecurityException) {
            return PinUnlockResult.KeystoreFailure(e)
        } catch (e: ProviderException) {
            return PinUnlockResult.KeystoreFailure(e)
        } catch (e: IllegalArgumentException) {
            return PinUnlockResult.KeystoreFailure(e)
        }

        return kdf.derive(pin, stored.salt, stored.params).use { kek ->
            try {
                PinUnlockResult.Success(SecretBytes(Gcm.open(SecretKeySpec(kek.bytes(), AES), inner, AAD_PIN_INNER)))
            } catch (e: AEADBadTagException) {
                PinUnlockResult.WrongPin(e)
            }
        }
    }

    /** wrapped_pin = GCM(device_wrap, iv_inner ‖ GCM(Argon2id(pin, salt), dek)). The KEK is wiped. */
    private fun sealPinWrap(pin: CharArray, salt: ByteArray, params: Argon2Params, dek: SecretBytes): Gcm.Box =
        kdf.derive(pin, salt, params).use { kek ->
            val inner = Gcm.seal(SecretKeySpec(kek.bytes(), AES), dek.bytes(), AAD_PIN_INNER)
            Gcm.seal(keys.getOrCreateDeviceWrapKey(), inner.toBytes(), AAD_PIN_OUTER)
        }

    private fun PinUnlockResult.toChangeResult(): PinChangeResult = when (this) {
        is PinUnlockResult.WrongPin -> PinChangeResult.WrongPin(cause)
        is PinUnlockResult.KeystoreFailure -> PinChangeResult.KeystoreFailure(cause)
        PinUnlockResult.NotSetUp -> PinChangeResult.NotSetUp
        is PinUnlockResult.Success -> {
            dek.wipe()
            error("not a failure")
        }
    }

    /**
     * Step 1 of enabling biometrics: creates a fresh bio_wrap key and returns an ENCRYPT cipher for
     * BiometricPrompt. (A biometric-bound key needs authentication for encryption too.)
     */
    override suspend fun biometricEnrollmentCipher(): BiometricCipherResult = withContext(dispatcher) {
        try {
            BiometricCipherResult.Ready(bioCiphers.enrollmentCipher())
        } catch (e: GeneralSecurityException) {
            keys.deleteBioWrapKey()
            BiometricCipherResult.Unavailable(e)
        } catch (e: IllegalStateException) {
            keys.deleteBioWrapKey()
            BiometricCipherResult.Unavailable(e)
        } catch (e: ProviderException) {
            keys.deleteBioWrapKey()
            BiometricCipherResult.Unavailable(e)
        }
    }

    /** Step 2: after BiometricPrompt succeeded, wrap the (unlocked) DEK with the authorized cipher. */
    override suspend fun enableBiometric(dek: SecretBytes, authenticatedCipher: Cipher): Unit = withContext(dispatcher) {
        check(store.readPinWrap() != null) { "Set up the PIN before enabling biometrics" }
        val box = Gcm.sealWith(authenticatedCipher, dek.bytes(), AAD_BIO)
        store.writeBioWrap(StoredBioWrap(box))
    }

    /**
     * Cipher for biometric unlock. On a permanently invalidated or missing bio_wrap key, disables the
     * biometric path (deletes key + wrapped_bio) and returns [BiometricCipherResult.Invalidated].
     */
    override suspend fun biometricUnlockCipher(): BiometricCipherResult = withContext(dispatcher) {
        val stored = store.readBioWrap() ?: return@withContext BiometricCipherResult.NotEnabled
        when (val outcome = bioCiphers.unlockCipher(stored.box.iv)) {
            is BiometricCipherProvider.Outcome.Ready -> BiometricCipherResult.Ready(outcome.cipher)
            is BiometricCipherProvider.Outcome.Invalidated -> {
                disableBiometricInternal()
                BiometricCipherResult.Invalidated
            }
        }
    }

    override suspend fun unlockWithBiometricCipher(authenticatedCipher: Cipher): BiometricUnlockResult =
        withContext(dispatcher) {
            val stored = store.readBioWrap() ?: return@withContext BiometricUnlockResult.NotEnabled
            try {
                BiometricUnlockResult.Success(SecretBytes(Gcm.openWith(authenticatedCipher, stored.box.ct, AAD_BIO)))
            } catch (e: GeneralSecurityException) {
                BiometricUnlockResult.Failed(e)
            } catch (e: ProviderException) {
                BiometricUnlockResult.Failed(e)
            }
        }

    /** Deletes bio_wrap and wrapped_bio. The PIN path is untouched. */
    override suspend fun disableBiometric(): Unit = withContext(dispatcher) { disableBiometricInternal() }

    private suspend fun disableBiometricInternal() {
        store.clearBioWrap()
        keys.deleteBioWrapKey()
    }

    internal companion object {
        const val DEK_BYTES = 32
        private const val AES = "AES"

        // Domain separation between the three GCM layers (bound as AAD, not encrypted).
        val AAD_PIN_INNER: ByteArray = "password-storage/v1/pin-inner".toByteArray(Charsets.US_ASCII)
        val AAD_PIN_OUTER: ByteArray = "password-storage/v1/pin-outer".toByteArray(Charsets.US_ASCII)
        val AAD_BIO: ByteArray = "password-storage/v1/bio".toByteArray(Charsets.US_ASCII)
    }
}
