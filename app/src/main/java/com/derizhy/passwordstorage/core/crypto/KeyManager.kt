package com.derizhy.passwordstorage.core.crypto

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Android Keystore AES-256-GCM keys (security.md §1).
 *
 * - `device_wrap`: no user auth. Outer layer of the PIN path: ties wrapped_pin to this device so
 *   the 10^8 PIN space cannot be brute-forced off-device.
 * - `bio_wrap`: strong-biometric auth on every use, invalidated by new biometric enrollment.
 *
 * Both try StrongBox first (API 28+) and fall back on StrongBoxUnavailableException.
 * [aliasPrefix] exists only so instrumented tests never touch the real keys.
 */
public class KeyManager(aliasPrefix: String = "") {
    internal val deviceAlias: String = aliasPrefix + DEVICE_WRAP
    internal val bioAlias: String = aliasPrefix + BIO_WRAP

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existing(alias: String): SecretKey? = keyStore().getKey(alias, null) as? SecretKey

    /** Used at PIN setup only. */
    public fun getOrCreateDeviceWrapKey(): SecretKey = existing(deviceAlias) ?: generate(deviceAlias, forBiometric = false)

    /** Used at unlock. Never creates: a missing key means the vault is unrecoverable, not "start over". */
    public fun getDeviceWrapKey(): SecretKey? = existing(deviceAlias)

    /**
     * Creates a fresh bio_wrap key, replacing any old one.
     * Throws (IllegalStateException / InvalidAlgorithmParameterException) when there is no secure
     * lock screen or no strong biometric enrolled.
     */
    public fun createBioWrapKey(): SecretKey {
        deleteBioWrapKey()
        return generate(bioAlias, forBiometric = true)
    }

    public fun getBioWrapKey(): SecretKey? = existing(bioAlias)

    public fun deleteBioWrapKey() {
        keyStore().run { if (containsAlias(bioAlias)) deleteEntry(bioAlias) }
    }

    /** Removes both keys. Only for a deliberate vault reset (and tests). Destroys access to the DEK. */
    internal fun deleteAllKeys() {
        keyStore().run {
            if (containsAlias(deviceAlias)) deleteEntry(deviceAlias)
            if (containsAlias(bioAlias)) deleteEntry(bioAlias)
        }
    }

    private fun generate(alias: String, forBiometric: Boolean): SecretKey {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return generate(alias, forBiometric, strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                // No StrongBox on this device: fall through to TEE-backed key.
            }
        }
        return generate(alias, forBiometric, strongBox = false)
    }

    private fun generate(alias: String, forBiometric: Boolean, strongBox: Boolean): SecretKey {
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val spec = KeyGenParameterSpec.Builder(alias, purposes)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_BITS)
            .setRandomizedEncryptionRequired(true)
            .apply {
                if (forBiometric) {
                    setUserAuthenticationRequired(true)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    } else {
                        @Suppress("DEPRECATION")
                        setUserAuthenticationValidityDurationSeconds(-1)
                    }
                    setInvalidatedByBiometricEnrollment(true)
                }
                if (strongBox && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    setIsStrongBoxBacked(true)
                }
            }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    public companion object {
        internal const val ANDROID_KEYSTORE = "AndroidKeyStore"
        public const val DEVICE_WRAP: String = "device_wrap"
        public const val BIO_WRAP: String = "bio_wrap"
        private const val KEY_BITS = 256
    }
}
