package com.derizhy.passwordstorage.core.crypto

import android.security.keystore.KeyPermanentlyInvalidatedException
import javax.crypto.Cipher

/**
 * Builds the Cipher that goes into BiometricPrompt.CryptoObject. The cipher only becomes usable
 * after the user authenticates with a strong biometric.
 */
public class BiometricCipherProvider(private val keys: KeyManager) {

    internal sealed interface Outcome {
        data class Ready(val cipher: Cipher) : Outcome

        /** Key permanently invalidated (new enrollment / lock screen removed) or missing. */
        data class Invalidated(val cause: Throwable) : Outcome
    }

    /** Fresh bio_wrap key + encrypt cipher, for enrollment. Throws if biometrics are unavailable. */
    internal fun enrollmentCipher(): Cipher = Gcm.encryptCipher(keys.createBioWrapKey())

    internal fun unlockCipher(iv: ByteArray): Outcome {
        val key = keys.getBioWrapKey()
            ?: return Outcome.Invalidated(IllegalStateException("bio_wrap key missing"))
        return try {
            Outcome.Ready(Gcm.decryptCipher(key, iv))
        } catch (e: KeyPermanentlyInvalidatedException) {
            Outcome.Invalidated(e)
        }
    }
}
