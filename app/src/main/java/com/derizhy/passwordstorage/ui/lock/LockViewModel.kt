package com.derizhy.passwordstorage.ui.lock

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
import com.derizhy.passwordstorage.core.security.UnlockResult
import com.derizhy.passwordstorage.ui.components.BiometricOutcome
import com.derizhy.passwordstorage.ui.components.PinBuffer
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
import javax.crypto.Cipher

public data class LockUiState(
    val filled: Int = 0,
    val inputEnabled: Boolean = true,
    val shakeKey: Int = 0,
    val message: LockMessage? = null,
    val biometricAvailable: Boolean = false,
)

public sealed interface LockMessage {
    /** [attemptsLeft] = tries remaining until the next failure starts a timed lockout (0 = unknown). */
    public data class WrongPin(val attemptsLeft: Int) : LockMessage
    public data class LockedOut(val remainingSeconds: Int) : LockMessage
    public data object KeystoreFailure : LockMessage
    public data object BiometricInvalidated : LockMessage
    public data class BiometricError(val text: String) : LockMessage
}

public sealed interface LockEvent {
    public data class Digit(val digit: Int) : LockEvent
    public data object Backspace : LockEvent
    public data object BiometricClicked : LockEvent
}

/**
 * Lock screen logic. The PIN lives only in [PinBuffer]; the UI state exposes just the digit count.
 * Auto-submits on the 8th digit. Shows the lockout countdown and offers biometric unlock once on
 * entry when enabled.
 */
public class LockViewModel internal constructor(
    private val lockState: LockStateManager,
    private val lockout: LockoutPolicy,
    private val biometricKeys: BiometricKeys,
) : ViewModel() {

    private val buffer = PinBuffer()
    private val _state = MutableStateFlow(LockUiState())
    public val state: StateFlow<LockUiState> = _state.asStateFlow()

    private val _biometricRequests = Channel<Cipher>(Channel.BUFFERED)

    /** Ciphers to show in BiometricPrompt (CryptoObject). Collected by the Route. */
    public val biometricRequests: Flow<Cipher> = _biometricRequests.receiveAsFlow()

    private var countdown: Job? = null
    private var vaultUnreadable = false

    init {
        viewModelScope.launch {
            val enabled = biometricKeys.isBiometricEnabled()
            _state.update { it.copy(biometricAvailable = enabled) }
            val lockedOut = refreshLockout()
            if (enabled && !lockedOut) requestBiometric()
        }
    }

    public fun onEvent(event: LockEvent) {
        when (event) {
            is LockEvent.Digit -> onDigit(event.digit)
            LockEvent.Backspace -> {
                if (!_state.value.inputEnabled) return
                buffer.backspace()
                _state.update { it.copy(filled = buffer.count) }
            }
            LockEvent.BiometricClicked -> viewModelScope.launch { requestBiometric() }
        }
    }

    public fun onBiometricOutcome(outcome: BiometricOutcome) {
        when (outcome) {
            is BiometricOutcome.Success -> viewModelScope.launch {
                when (val r = lockState.unlockWithBiometric(outcome.cipher)) {
                    is UnlockResult.BiometricFailed ->
                        _state.update { it.copy(message = LockMessage.BiometricError(r.cause.message.orEmpty())) }
                    else -> Unit // Success: the nav guard leaves this screen.
                }
            }
            BiometricOutcome.Cancelled -> Unit
            is BiometricOutcome.Error -> _state.update { it.copy(message = LockMessage.BiometricError(outcome.message)) }
        }
    }

    private fun onDigit(digit: Int) {
        if (!_state.value.inputEnabled) return
        val full = buffer.append(digit)
        _state.update { it.copy(filled = buffer.count) }
        if (full) submit()
    }

    private fun submit() {
        val pin = buffer.take()
        _state.update { it.copy(filled = PinBuffer.PIN_LENGTH, inputEnabled = false) }
        viewModelScope.launch {
            when (val r = lockState.unlockWithPin(pin)) { // wipes pin
                UnlockResult.Success -> _state.update { it.copy(filled = 0, message = null) }
                is UnlockResult.WrongPin -> {
                    _state.update {
                        it.copy(
                            filled = 0,
                            inputEnabled = true,
                            shakeKey = it.shakeKey + 1,
                            message = LockMessage.WrongPin(attemptsLeft(r.failedAttempts)),
                        )
                    }
                    if (r.lockoutMillis > 0) startCountdown()
                }
                is UnlockResult.LockedOut -> {
                    _state.update { it.copy(filled = 0) }
                    startCountdown()
                }
                is UnlockResult.KeystoreFailure -> {
                    vaultUnreadable = true
                    _state.update { it.copy(filled = 0, inputEnabled = false, message = LockMessage.KeystoreFailure) }
                }
                UnlockResult.Interrupted, UnlockResult.NotSetUp, is UnlockResult.BiometricFailed ->
                    _state.update { it.copy(filled = 0, inputEnabled = true) }
            }
        }
    }

    /** Returns true if currently locked out. */
    private suspend fun refreshLockout(): Boolean {
        val lockedOut = lockout.status() is LockoutStatus.LockedOut
        if (lockedOut) startCountdown()
        return lockedOut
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
                                message = it.message.takeUnless { m -> m is LockMessage.LockedOut },
                            )
                        }
                        return@launch
                    }
                    is LockoutStatus.LockedOut -> {
                        val seconds = ((s.remainingMillis + 999) / 1000).toInt()
                        _state.update { it.copy(inputEnabled = false, message = LockMessage.LockedOut(seconds)) }
                        val toNextSecond = s.remainingMillis % 1000
                        delay(if (toNextSecond == 0L) 1000 else toNextSecond)
                    }
                }
            }
        }
    }

    private suspend fun requestBiometric() {
        when (val r = biometricKeys.biometricUnlockCipher()) {
            is BiometricCipherResult.Ready -> _biometricRequests.send(r.cipher)
            BiometricCipherResult.Invalidated ->
                _state.update { it.copy(biometricAvailable = false, message = LockMessage.BiometricInvalidated) }
            BiometricCipherResult.NotEnabled, is BiometricCipherResult.Unavailable ->
                _state.update { it.copy(biometricAvailable = false) }
        }
    }

    override fun onCleared() {
        buffer.clear()
    }

    public companion object {
        internal fun attemptsLeft(failedAttempts: Int): Int =
            (LockoutPolicy.FREE_ATTEMPTS + 1 - failedAttempts).coerceAtLeast(0)

        public fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer { LockViewModel(container.lockStateManager, container.lockoutPolicy, container.dekVault) }
        }
    }
}
