package com.nikola.passwordstorage.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nikola.passwordstorage.AppContainer
import com.nikola.passwordstorage.core.crypto.BiometricCipherResult
import com.nikola.passwordstorage.core.crypto.BiometricKeys
import com.nikola.passwordstorage.core.security.LockStateManager
import com.nikola.passwordstorage.ui.components.BiometricOutcome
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

public data class SettingsUiState(
    /** Shown when the device has strong biometrics, or when it is on (so it can be turned off). */
    val biometricToggleVisible: Boolean = false,
    val biometricEnabled: Boolean = false,
    val biometricBusy: Boolean = false,
)

public sealed interface SettingsEvent {
    public data object LockNow : SettingsEvent
    public data object ToggleBiometric : SettingsEvent
}

/** One-shot messages shown as a Snackbar. */
public sealed interface SettingsMessage {
    public data object BiometricEnabled : SettingsMessage
    public data object BiometricDisabled : SettingsMessage
    public data object BiometricUnavailable : SettingsMessage
    public data class BiometricError(val text: String) : SettingsMessage
}

/** v2-features.md §0: biometric toggle and Lock now. Change PIN is a separate screen. */
public class SettingsViewModel internal constructor(
    private val lockState: LockStateManager,
    private val biometricKeys: BiometricKeys,
    private val canUseStrongBiometrics: () -> Boolean,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    public val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private val _messages = Channel<SettingsMessage>(Channel.BUFFERED)
    public val messages: Flow<SettingsMessage> = _messages.receiveAsFlow()

    private val _biometricRequests = Channel<Cipher>(Channel.BUFFERED)
    public val biometricRequests: Flow<Cipher> = _biometricRequests.receiveAsFlow()

    init {
        viewModelScope.launch { refreshBiometric() }
    }

    public fun onEvent(event: SettingsEvent) {
        when (event) {
            SettingsEvent.LockNow -> lockState.lock()
            SettingsEvent.ToggleBiometric -> toggleBiometric()
        }
    }

    public fun onBiometricOutcome(outcome: BiometricOutcome) {
        viewModelScope.launch {
            when (outcome) {
                is BiometricOutcome.Success -> try {
                    lockState.enableBiometric(outcome.cipher)
                    _state.update { it.copy(biometricBusy = false, biometricEnabled = true) }
                    _messages.send(SettingsMessage.BiometricEnabled)
                } catch (e: GeneralSecurityException) {
                    enrollmentFailed(SettingsMessage.BiometricError(e.message.orEmpty()))
                } catch (e: IllegalStateException) {
                    // Includes VaultLockedException: locked meanwhile; the nav guard takes over.
                    enrollmentFailed(null)
                }
                BiometricOutcome.Cancelled -> enrollmentFailed(null)
                is BiometricOutcome.Error -> enrollmentFailed(SettingsMessage.BiometricError(outcome.message))
            }
        }
    }

    private fun toggleBiometric() {
        if (_state.value.biometricBusy) return
        _state.update { it.copy(biometricBusy = true) }
        viewModelScope.launch {
            if (_state.value.biometricEnabled) {
                biometricKeys.disableBiometric()
                _state.update { it.copy(biometricBusy = false, biometricEnabled = false) }
                refreshBiometric()
                _messages.send(SettingsMessage.BiometricDisabled)
                return@launch
            }
            when (val r = biometricKeys.biometricEnrollmentCipher()) {
                is BiometricCipherResult.Ready -> _biometricRequests.send(r.cipher)
                else -> enrollmentFailed(SettingsMessage.BiometricUnavailable)
            }
        }
    }

    /** Removes a half-created bio key (no wrapped DEK yet) and reports [message] if any. */
    private suspend fun enrollmentFailed(message: SettingsMessage?) {
        try {
            biometricKeys.disableBiometric()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best effort: an unusable leftover key is harmless and replaced on the next enrollment.
        }
        _state.update { it.copy(biometricBusy = false, biometricEnabled = false) }
        message?.let { _messages.send(it) }
    }

    private suspend fun refreshBiometric() {
        val enabled = biometricKeys.isBiometricEnabled()
        _state.update {
            it.copy(biometricEnabled = enabled, biometricToggleVisible = enabled || canUseStrongBiometrics())
        }
    }

    public companion object {
        public fun factory(container: AppContainer, canUseStrongBiometrics: () -> Boolean): ViewModelProvider.Factory =
            viewModelFactory {
                initializer { SettingsViewModel(container.lockStateManager, container.dekVault, canUseStrongBiometrics) }
            }
    }
}
