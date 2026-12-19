package com.derizhy.passwordstorage.ui.components

import androidx.biometric.AuthenticationRequest
import androidx.biometric.AuthenticationResult
import androidx.biometric.AuthenticationResultCallback
import androidx.biometric.BiometricPrompt
import androidx.biometric.compose.rememberAuthenticationLauncher
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import javax.crypto.Cipher

/** A request from a ViewModel to show BiometricPrompt bound to [cipher] (CryptoObject). */
internal class BiometricRequest(val cipher: Cipher, val title: String, val negativeText: String)

public sealed interface BiometricOutcome {
    /** Authenticated: [cipher] is now authorized for one operation. */
    public class Success(public val cipher: Cipher) : BiometricOutcome

    /** User dismissed or chose the negative button ("Use PIN"). Not an error. */
    public data object Cancelled : BiometricOutcome

    /** System error (e.g. biometric lockout). [message] is the system's localized text. */
    public data class Error(val message: String) : BiometricOutcome
}

/**
 * Remembers a launcher that shows a Class 3 (strong) BiometricPrompt with a CryptoObject and
 * reports a [BiometricOutcome]. Must be called unconditionally from composition.
 */
@Composable
internal fun rememberBiometricLauncher(onOutcome: (BiometricOutcome) -> Unit): (BiometricRequest) -> Unit {
    val currentOnOutcome = rememberUpdatedState(onOutcome)
    val launcher = rememberAuthenticationLauncher(
        object : AuthenticationResultCallback {
            override fun onAuthResult(result: AuthenticationResult) {
                currentOnOutcome.value(result.toOutcome())
            }
        },
    )
    return { request ->
        launcher.launch(
            AuthenticationRequest.biometricRequest(
                request.title,
                // The only fallback is our own negative button ("Use PIN" / "Cancel"); no device credential.
                AuthenticationRequest.Biometric.Fallback.CustomOption(request.negativeText),
            ) {
                setMinStrength(
                    AuthenticationRequest.Biometric.Strength.Class3(BiometricPrompt.CryptoObject(request.cipher)),
                )
            },
        )
    }
}

private fun AuthenticationResult.toOutcome(): BiometricOutcome = when (this) {
    is AuthenticationResult.Success -> crypto?.cipher?.let { BiometricOutcome.Success(it) }
        ?: BiometricOutcome.Error("")
    is AuthenticationResult.Error -> when (errorCode) {
        BiometricPrompt.ERROR_USER_CANCELED,
        BiometricPrompt.ERROR_NEGATIVE_BUTTON,
        BiometricPrompt.ERROR_CANCELED,
        -> BiometricOutcome.Cancelled
        else -> BiometricOutcome.Error(errString.toString())
    }
    // CustomFallbackSelected = the user tapped our negative button.
    else -> BiometricOutcome.Cancelled
}
