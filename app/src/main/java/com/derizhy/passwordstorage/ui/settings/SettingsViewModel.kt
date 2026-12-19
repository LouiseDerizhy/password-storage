package com.derizhy.passwordstorage.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.derizhy.passwordstorage.AppContainer
import com.derizhy.passwordstorage.core.crypto.BiometricKeys
import com.derizhy.passwordstorage.core.security.LockStateManager
import com.derizhy.passwordstorage.data.prefs.AppearanceStore
import com.derizhy.passwordstorage.domain.AppLanguage
import com.derizhy.passwordstorage.domain.ThemeMode
import com.derizhy.passwordstorage.i18n.LanguageSettings
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

public data class SettingsUiState(
    /** Shown when the device has strong biometrics, or when it is on (so it can be turned off). */
    val biometricToggleVisible: Boolean = false,
    val biometricEnabled: Boolean = false,
    val biometricBusy: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
)

public sealed interface SettingsEvent {
    public data object LockNow : SettingsEvent

    /** On → off directly. Off → on goes through the PIN screen ([SettingsViewModel.enableRequests]). */
    public data object ToggleBiometric : SettingsEvent

    /** Biometric unlock was turned on by the PIN screen: re-read the state and announce it. */
    public data object BiometricEnabledElsewhere : SettingsEvent

    /** Settings → Appearance → Theme. Applied app-wide at once (MainActivity observes the store). */
    public data class SetTheme(val mode: ThemeMode) : SettingsEvent

    /** Settings → Appearance → Language. */
    public data class SetLanguage(val language: AppLanguage) : SettingsEvent
}

/** One-shot messages shown as a Snackbar. */
public sealed interface SettingsMessage {
    public data object BiometricEnabled : SettingsMessage
    public data object BiometricDisabled : SettingsMessage
    public data object BiometricUnavailable : SettingsMessage
    public data class BiometricError(val text: String) : SettingsMessage
}

/**
 * v2-features.md §0: biometric toggle and Lock now (locks, then closes the app). Change PIN is a separate screen.
 *
 * Turning biometric unlock ON is not done here: it needs the app PIN first (EnableBiometric screen),
 * so someone holding the unlocked phone cannot add a biometric path and use it to pass the export
 * re-authentication. Turning it OFF only removes access and stays a single tap.
 */
public class SettingsViewModel internal constructor(
    private val lockState: LockStateManager,
    private val biometricKeys: BiometricKeys,
    private val appearance: AppearanceStore,
    private val languages: LanguageSettings,
    private val canUseStrongBiometrics: () -> Boolean,
) : ViewModel() {

    private val _state = MutableStateFlow(SettingsUiState())
    public val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    private val _messages = Channel<SettingsMessage>(Channel.BUFFERED)
    public val messages: Flow<SettingsMessage> = _messages.receiveAsFlow()

    private val _enableRequests = Channel<Unit>(Channel.CONFLATED)

    /** Emits when the user asked to turn biometric unlock on: the Route opens the PIN screen. */
    public val enableRequests: Flow<Unit> = _enableRequests.receiveAsFlow()

    private val _closeRequests = Channel<Unit>(Channel.CONFLATED)

    /** Emits after Lock now has locked the vault: the Route closes the app (finishAndRemoveTask). */
    public val closeRequests: Flow<Unit> = _closeRequests.receiveAsFlow()

    private val _recreateRequests = Channel<Unit>(Channel.CONFLATED)

    /** Emits when a language change needs the activity recreated (Android 8–12). */
    public val recreateRequests: Flow<Unit> = _recreateRequests.receiveAsFlow()

    init {
        viewModelScope.launch { refreshBiometric() }
        viewModelScope.launch { _state.update { it.copy(language = languages.current()) } }
        viewModelScope.launch { appearance.themeMode.collect { mode -> _state.update { it.copy(themeMode = mode) } } }
    }

    public fun onEvent(event: SettingsEvent) {
        when (event) {
            SettingsEvent.LockNow -> {
                // Lock first (DEK wiped, DB closed), then close: the app never leaves unlocked.
                lockState.lock()
                _closeRequests.trySend(Unit)
            }
            SettingsEvent.ToggleBiometric -> toggleBiometric()
            is SettingsEvent.SetTheme -> viewModelScope.launch { appearance.setThemeMode(event.mode) }
            is SettingsEvent.SetLanguage -> setLanguage(event.language)
            SettingsEvent.BiometricEnabledElsewhere -> viewModelScope.launch {
                refreshBiometric()
                if (_state.value.biometricEnabled) _messages.send(SettingsMessage.BiometricEnabled)
            }
        }
    }

    private fun setLanguage(language: AppLanguage) {
        if (language == _state.value.language) return
        _state.update { it.copy(language = language) }
        viewModelScope.launch {
            if (languages.set(language)) _recreateRequests.send(Unit)
        }
    }

    private fun toggleBiometric() {
        if (_state.value.biometricBusy) return
        if (!_state.value.biometricEnabled) {
            _enableRequests.trySend(Unit)
            return
        }
        _state.update { it.copy(biometricBusy = true) }
        viewModelScope.launch {
            try {
                biometricKeys.disableBiometric()
            } finally {
                _state.update { it.copy(biometricBusy = false) }
            }
            refreshBiometric()
            _messages.send(SettingsMessage.BiometricDisabled)
        }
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
                initializer {
                    SettingsViewModel(
                        container.lockStateManager,
                        container.dekVault,
                        container.appearanceStore,
                        container.languageSettings,
                        canUseStrongBiometrics,
                    )
                }
            }
    }
}
