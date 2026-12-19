package com.derizhy.passwordstorage.ui.biometric

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.derizhy.passwordstorage.AppContainer
import com.derizhy.passwordstorage.core.crypto.BiometricCipherResult
import com.derizhy.passwordstorage.core.crypto.BiometricKeys
import com.derizhy.passwordstorage.core.security.LockStateManager
import com.derizhy.passwordstorage.core.security.LockoutPolicy
import com.derizhy.passwordstorage.core.security.LockoutStatus
import com.derizhy.passwordstorage.core.security.PinCheckResult
import com.derizhy.passwordstorage.ui.components.BiometricOutcome
import com.derizhy.passwordstorage.ui.components.PinBuffer
import com.derizhy.passwordstorage.ui.lock.LockViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.GeneralSecurityException
import javax.crypto.Cipher

/** Pin (enter the app PIN) → Enrolling (BiometricPrompt open, key being wrapped). */
public enum class EnableBiometricStep { Pin, Enrolling }

public data class EnableBiometricUiState(
    val step: EnableBiometricStep = EnableBiometricStep.Pin,
    val filled: Int = 0,
    val inputEnabled: Boolean = true,
    /** True while the PIN is being checked (Argon2, about a second). */
    val busy: Boolean = false,
    val shakeKey: Int = 0,
    val message: EnableBiometricMessage? = null,
)

public sealed interface EnableBiometricMessage {
    public data class WrongPin(val attemptsLeft: Int) : EnableBiometricMessage
    public data class LockedOut(val remainingSeconds: Int) : EnableBiometricMessage
    public data object KeystoreFailure : EnableBiometricMessage
    public data object Unavailable : EnableBiometricMessage
    public data class BiometricError(val text: String) : EnableBiometricMessage
}

public sealed interface EnableBiometricEvent {
    public data class Digit(val digit: Int) : EnableBiometricEvent
    public data object Backspace : EnableBiometricEvent
}

/**
 * Turning biometric unlock on requires the app PIN first. Without this, anyone holding the
 * unlocked phone whose biometric is enrolled on the device (or who uses the owner's) could turn it
 * on and then pass the export re-authentication (security.md §6) with that biometric.
 *
 * The PIN is checked by unwrapping the DEK ([LockStateManager.verifyPin]) and counts toward the
 * shared lockout. Only after a correct PIN is a bio_wrap key created and BiometricPrompt shown; a
 * prompt result is accepted only while this screen is waiting for one, so it cannot enable anything
 * without the PIN. A cancelled or failed prompt cleans up the half-created key and asks for the PIN
 * again.
 */
public class EnableBiometricViewModel internal constructor(
    private val lockState: LockStateManager,
    private val lockout: LockoutPolicy,
    private val biometricKeys: BiometricKeys,
) : ViewModel() {

    private val buffer = PinBuffer()
    private var countdown: Job? = null
    private var vaultUnreadable = false

    /** Set only between a correct PIN and the prompt's result: the one-shot authorization. */
    private var awaitingPrompt = false

    private val _state = MutableStateFlow(EnableBiometricUiState())
    public val state: StateFlow<EnableBiometricUiState> = _state.asStateFlow()

    private val _biometricRequests = Channel<Cipher>(Channel.BUFFERED)

    /** Ciphers to show in BiometricPrompt (CryptoObject). Collected by the Route. */
    public val biometricRequests: Flow<Cipher> = _biometricRequests.receiveAsFlow()

    private val _done = Channel<Unit>(Channel.CONFLATED)

    /** Emits once biometric unlock is on. */
    public val done: Flow<Unit> = _done.receiveAsFlow()

    init {
        viewModelScope.launch {
            if (lockout.status() is LockoutStatus.LockedOut) startCountdown()
        }
    }

    public fun onEvent(event: EnableBiometricEvent) {
        when (event) {
            is EnableBiometricEvent.Digit -> onDigit(event.digit)
            EnableBiometricEvent.Backspace -> {
                if (!_state.value.inputEnabled || _state.value.step != EnableBiometricStep.Pin) return
                buffer.backspace()
                _state.update { it.copy(filled = buffer.count) }
            }
        }
    }

    public fun onBiometricOutcome(outcome: BiometricOutcome) {
        // No correct PIN just before: ignore (stray or replayed result).
        if (!awaitingPrompt) return
        awaitingPrompt = false
        viewModelScope.launch {
            when (outcome) {
                is BiometricOutcome.Success -> try {
                    lockState.enableBiometric(outcome.cipher)
                    _done.trySend(Unit)
                } catch (e: GeneralSecurityException) {
                    enrollmentFailed(EnableBiometricMessage.BiometricError(e.message.orEmpty()))
                } catch (e: IllegalStateException) {
                    // Includes VaultLockedException: locked meanwhile; the nav guard takes over.
                    enrollmentFailed(null)
                }
                BiometricOutcome.Cancelled -> enrollmentFailed(null)
                is BiometricOutcome.Error -> enrollmentFailed(EnableBiometricMessage.BiometricError(outcome.message))
            }
        }
    }

    private fun onDigit(digit: Int) {
        val s = _state.value
        if (s.step != EnableBiometricStep.Pin || !s.inputEnabled || s.busy) return
        val full = buffer.append(digit)
        _state.update { it.copy(filled = buffer.count) }
        if (!full) return
        val pin = buffer.take()
        _state.update { it.copy(filled = PinBuffer.PIN_LENGTH, busy = true, inputEnabled = false, message = null) }
        viewModelScope.launch {
            val result = lockState.verifyPin(pin) // wipes pin
            _state.update { it.copy(busy = false, filled = 0) }
            when (result) {
                PinCheckResult.Success -> startEnrollment()
                is PinCheckResult.WrongPin -> {
                    _state.update {
                        it.copy(
                            inputEnabled = true,
                            shakeKey = it.shakeKey + 1,
                            message = EnableBiometricMessage.WrongPin(LockViewModel.attemptsLeft(result.failedAttempts)),
                        )
                    }
                    if (result.lockoutMillis > 0) startCountdown()
                }
                is PinCheckResult.LockedOut -> startCountdown()
                is PinCheckResult.KeystoreFailure -> {
                    vaultUnreadable = true
                    _state.update { it.copy(inputEnabled = false, message = EnableBiometricMessage.KeystoreFailure) }
                }
                PinCheckResult.VaultLocked, is PinCheckResult.BiometricFailed -> _state.update { it.copy(inputEnabled = true) }
            }
        }
    }

    private suspend fun startEnrollment() {
        _state.update { it.copy(step = EnableBiometricStep.Enrolling, inputEnabled = false, message = null) }
        when (val r = biometricKeys.biometricEnrollmentCipher()) {
            is BiometricCipherResult.Ready -> {
                awaitingPrompt = true
                _biometricRequests.send(r.cipher)
            }
            else -> enrollmentFailed(EnableBiometricMessage.Unavailable)
        }
    }

    /** Removes a half-created bio key (no wrapped DEK yet) and asks for the PIN again. */
    private suspend fun enrollmentFailed(message: EnableBiometricMessage?) {
        try {
            biometricKeys.disableBiometric()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best effort: an unusable leftover key is harmless and replaced on the next enrollment.
        }
        buffer.clear()
        _state.update {
            it.copy(step = EnableBiometricStep.Pin, filled = 0, inputEnabled = !vaultUnreadable, busy = false, message = message)
        }
    }

    private fun startCountdown() {
        countdown?.cancel()
        countdown = viewModelScope.launch {
            while (true) {
                when (val s = lockout.status()) {
                    LockoutStatus.Open -> {
                        _state.update {
                            it.copy(
                                inputEnabled = !vaultUnreadable,
                                message = it.message.takeUnless { m -> m is EnableBiometricMessage.LockedOut },
                            )
                        }
                        return@launch
                    }
                    is LockoutStatus.LockedOut -> {
                        val seconds = ((s.remainingMillis + 999) / 1000).toInt()
                        _state.update { it.copy(inputEnabled = false, message = EnableBiometricMessage.LockedOut(seconds)) }
                        val toNextSecond = s.remainingMillis % 1000
                        delay(if (toNextSecond == 0L) 1000 else toNextSecond)
                    }
                }
            }
        }
    }

    override fun onCleared() {
        buffer.clear()
        awaitingPrompt = false
    }

    public companion object {
        public fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                EnableBiometricViewModel(container.lockStateManager, container.lockoutPolicy, container.dekVault)
            }
        }
    }
}
