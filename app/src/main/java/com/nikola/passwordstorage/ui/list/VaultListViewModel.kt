package com.nikola.passwordstorage.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nikola.passwordstorage.AppContainer
import com.nikola.passwordstorage.core.crypto.BiometricCipherResult
import com.nikola.passwordstorage.core.crypto.BiometricKeys
import com.nikola.passwordstorage.core.security.LockStateManager
import com.nikola.passwordstorage.data.repo.EntryStore
import com.nikola.passwordstorage.data.repo.VaultLockedException
import com.nikola.passwordstorage.domain.Entry
import com.nikola.passwordstorage.ui.components.BiometricOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.security.GeneralSecurityException
import javax.crypto.Cipher

/** One list row. Deliberately has no password: the list never holds one. */
public data class EntryRow(val id: Long, val service: String, val secondary: String?)

public data class VaultListUiState(
    val loading: Boolean = true,
    val rows: List<EntryRow> = emptyList(),
    val loadFailed: Boolean = false,
    /** The menu item shows when the device has strong biometrics, or when it is on (so it can be turned off). */
    val biometricToggleVisible: Boolean = false,
    val biometricEnabled: Boolean = false,
    val biometricBusy: Boolean = false,
) {
    val isEmpty: Boolean get() = !loading && !loadFailed && rows.isEmpty()
}

public sealed interface VaultListEvent {
    public data object LockNow : VaultListEvent
    public data object ToggleBiometric : VaultListEvent
}

/** One-shot messages shown as a Snackbar. */
public sealed interface VaultListMessage {
    public data object BiometricEnabled : VaultListMessage
    public data object BiometricDisabled : VaultListMessage
    public data object BiometricUnavailable : VaultListMessage
    public data class BiometricError(val text: String) : VaultListMessage
}

public class VaultListViewModel internal constructor(
    private val entries: EntryStore,
    private val lockState: LockStateManager,
    private val biometricKeys: BiometricKeys,
    private val canUseStrongBiometrics: () -> Boolean,
) : ViewModel() {

    private val _state = MutableStateFlow(VaultListUiState())
    public val state: StateFlow<VaultListUiState> = _state.asStateFlow()

    private val _messages = Channel<VaultListMessage>(Channel.BUFFERED)
    public val messages: Flow<VaultListMessage> = _messages.receiveAsFlow()

    private val _biometricRequests = Channel<Cipher>(Channel.BUFFERED)
    public val biometricRequests: Flow<Cipher> = _biometricRequests.receiveAsFlow()

    init {
        viewModelScope.launch {
            // observeEntries() throws right away when locked, so build it inside the flow.
            flow { emitAll(entries.observeEntries()) }
                .map { list -> list.map(::toRow) }
                .catch { e ->
                    // Locked: the nav guard is already leaving this screen; show nothing.
                    if (e !is VaultLockedException) _state.update { it.copy(loading = false, loadFailed = true) }
                }
                .collect { rows -> _state.update { it.copy(loading = false, loadFailed = false, rows = rows) } }
        }
        viewModelScope.launch { refreshBiometric() }
    }

    public fun onEvent(event: VaultListEvent) {
        when (event) {
            VaultListEvent.LockNow -> lockState.lock()
            VaultListEvent.ToggleBiometric -> toggleBiometric()
        }
    }

    public fun onBiometricOutcome(outcome: BiometricOutcome) {
        viewModelScope.launch {
            when (outcome) {
                is BiometricOutcome.Success -> try {
                    lockState.enableBiometric(outcome.cipher)
                    _state.update { it.copy(biometricBusy = false, biometricEnabled = true) }
                    _messages.send(VaultListMessage.BiometricEnabled)
                } catch (e: GeneralSecurityException) {
                    enrollmentFailed(VaultListMessage.BiometricError(e.message.orEmpty()))
                } catch (e: IllegalStateException) {
                    // Includes VaultLockedException: locked meanwhile; the nav guard takes over.
                    enrollmentFailed(null)
                }
                BiometricOutcome.Cancelled -> enrollmentFailed(null)
                is BiometricOutcome.Error -> enrollmentFailed(VaultListMessage.BiometricError(outcome.message))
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
                _messages.send(VaultListMessage.BiometricDisabled)
                return@launch
            }
            when (val r = biometricKeys.biometricEnrollmentCipher()) {
                is BiometricCipherResult.Ready -> _biometricRequests.send(r.cipher)
                else -> enrollmentFailed(VaultListMessage.BiometricUnavailable)
            }
        }
    }

    /** Removes a half-created bio key (no wrapped DEK yet) and reports [message] if any. */
    private suspend fun enrollmentFailed(message: VaultListMessage?) {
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
        /** Secondary line: first non-empty of username → email → phone. */
        internal fun toRow(entry: Entry): EntryRow =
            EntryRow(entry.id, entry.service, entry.username ?: entry.email ?: entry.phone)

        public fun factory(container: AppContainer, canUseStrongBiometrics: () -> Boolean): ViewModelProvider.Factory =
            viewModelFactory {
                initializer {
                    VaultListViewModel(
                        container.entryRepository,
                        container.lockStateManager,
                        container.dekVault,
                        canUseStrongBiometrics,
                    )
                }
            }
    }
}
