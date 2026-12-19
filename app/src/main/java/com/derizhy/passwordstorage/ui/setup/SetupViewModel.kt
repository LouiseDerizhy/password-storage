package com.derizhy.passwordstorage.ui.setup

import androidx.biometric.BiometricManager
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.derizhy.passwordstorage.AppContainer
import com.derizhy.passwordstorage.core.crypto.BiometricCipherResult
import com.derizhy.passwordstorage.core.crypto.BiometricKeys
import com.derizhy.passwordstorage.core.security.LockStateManager
import com.derizhy.passwordstorage.domain.WeakPinValidator
import com.derizhy.passwordstorage.ui.components.BiometricOutcome
import com.derizhy.passwordstorage.ui.components.PinBuffer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.GeneralSecurityException
import javax.crypto.Cipher

public enum class SetupStep { Enter, Confirm, Creating, BiometricOffer }

public data class SetupUiState(
    val step: SetupStep = SetupStep.Enter,
    val filled: Int = 0,
    val shakeKey: Int = 0,
    val message: SetupMessage? = null,
    val biometricBusy: Boolean = false,
)

public sealed interface SetupMessage {
    public data object Mismatch : SetupMessage
    public data object TooEasy : SetupMessage
    public data object CreateFailed : SetupMessage
    public data object BiometricUnavailable : SetupMessage
    public data class BiometricError(val text: String) : SetupMessage
}

public sealed interface SetupEvent {
    public data class Digit(val digit: Int) : SetupEvent
    public data object Backspace : SetupEvent
    public data object Back : SetupEvent
    public data object EnableBiometric : SetupEvent
    public data object SkipBiometric : SetupEvent
}

/**
 * First launch: enter PIN → confirm → create vault (Argon2 calibration, a few seconds) → optional
 * biometric opt-in → finished. Both PIN copies are CharArrays and are wiped on every path.
 */
public class SetupViewModel internal constructor(
    private val lockState: LockStateManager,
    private val biometricKeys: BiometricKeys,
    private val canUseStrongBiometrics: () -> Boolean,
) : ViewModel() {

    private val buffer = PinBuffer()
    private var firstPin: CharArray? = null

    private val _state = MutableStateFlow(SetupUiState())
    public val state: StateFlow<SetupUiState> = _state.asStateFlow()

    private val _biometricRequests = Channel<Cipher>(Channel.BUFFERED)
    public val biometricRequests: Flow<Cipher> = _biometricRequests.receiveAsFlow()

    private val _finished = Channel<Unit>(Channel.CONFLATED)

    /** Emits once when setup is complete and the app should show the vault. */
    public val finished: Flow<Unit> = _finished.receiveAsFlow()

    public fun onEvent(event: SetupEvent) {
        when (event) {
            is SetupEvent.Digit -> onDigit(event.digit)
            SetupEvent.Backspace -> {
                buffer.backspace()
                _state.update { it.copy(filled = buffer.count) }
            }
            SetupEvent.Back -> if (_state.value.step == SetupStep.Confirm) restart(message = null)
            SetupEvent.EnableBiometric -> enableBiometric()
            SetupEvent.SkipBiometric -> finish()
        }
    }

    public fun onBiometricOutcome(outcome: BiometricOutcome) {
        when (outcome) {
            is BiometricOutcome.Success -> viewModelScope.launch {
                try {
                    lockState.enableBiometric(outcome.cipher)
                    finish()
                } catch (e: GeneralSecurityException) {
                    biometricFailed(SetupMessage.BiometricError(e.message.orEmpty()))
                } catch (e: IllegalStateException) {
                    // Includes VaultLockedException: the app locked meanwhile; the nav guard takes over.
                    biometricFailed(SetupMessage.BiometricError(e.message.orEmpty()))
                }
            }
            BiometricOutcome.Cancelled -> viewModelScope.launch { biometricFailed(message = null) }
            is BiometricOutcome.Error -> viewModelScope.launch { biometricFailed(SetupMessage.BiometricError(outcome.message)) }
        }
    }

    private fun onDigit(digit: Int) {
        val step = _state.value.step
        if (step != SetupStep.Enter && step != SetupStep.Confirm) return
        val full = buffer.append(digit)
        _state.update { it.copy(filled = buffer.count) }
        if (!full) return
        if (step == SetupStep.Enter) {
            val pin = buffer.take()
            if (WeakPinValidator.isWeak(pin)) {
                pin.fill('\u0000')
                _state.update { it.copy(filled = 0, shakeKey = it.shakeKey + 1, message = SetupMessage.TooEasy) }
                return
            }
            firstPin = pin
            _state.update { it.copy(step = SetupStep.Confirm, filled = 0, message = null) }
        } else {
            confirm(buffer.take())
        }
    }

    private fun confirm(second: CharArray) {
        val first = checkNotNull(firstPin)
        val match = first.contentEquals(second)
        second.fill('\u0000')
        firstPin = null
        if (!match) {
            first.fill('\u0000')
            _state.update { it.copy(shakeKey = it.shakeKey + 1) }
            restart(SetupMessage.Mismatch)
            return
        }
        _state.update { it.copy(step = SetupStep.Creating, filled = 0, message = null) }
        viewModelScope.launch {
            try {
                lockState.setup(first) // wipes first
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Keystore/DataStore failure: reported to the user, never swallowed silently.
                restart(SetupMessage.CreateFailed)
                return@launch
            }
            if (canUseStrongBiometrics()) {
                _state.update { it.copy(step = SetupStep.BiometricOffer) }
            } else {
                finish()
            }
        }
    }

    private fun restart(message: SetupMessage?) {
        firstPin?.fill('\u0000')
        firstPin = null
        buffer.clear()
        _state.update { it.copy(step = SetupStep.Enter, filled = 0, message = message) }
    }

    private fun enableBiometric() {
        if (_state.value.biometricBusy) return
        _state.update { it.copy(biometricBusy = true, message = null) }
        viewModelScope.launch {
            when (val r = biometricKeys.biometricEnrollmentCipher()) {
                is BiometricCipherResult.Ready -> _biometricRequests.send(r.cipher)
                else -> biometricFailed(SetupMessage.BiometricUnavailable)
            }
        }
    }

    /** Cleans up a half-created bio key (no wrapped DEK) and stays on the offer. */
    private suspend fun biometricFailed(message: SetupMessage?) {
        biometricKeys.disableBiometric()
        _state.update { it.copy(biometricBusy = false, message = message) }
    }

    private fun finish() {
        _finished.trySend(Unit)
    }

    override fun onCleared() {
        buffer.clear()
        firstPin?.fill('\u0000')
        firstPin = null
    }

    public companion object {
        public fun factory(container: AppContainer, canUseStrongBiometrics: () -> Boolean): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { SetupViewModel(container.lockStateManager, container.dekVault, canUseStrongBiometrics) }
            }

        public fun strongBiometricsAvailable(manager: BiometricManager): Boolean =
            manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    }
}
