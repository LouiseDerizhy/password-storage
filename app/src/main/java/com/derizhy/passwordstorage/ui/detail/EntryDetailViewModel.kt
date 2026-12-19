package com.derizhy.passwordstorage.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.derizhy.passwordstorage.AppContainer
import com.derizhy.passwordstorage.core.security.SensitiveClipboard
import com.derizhy.passwordstorage.data.repo.EntryStore
import com.derizhy.passwordstorage.data.repo.VaultLockedException
import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.SortMode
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

public enum class DetailField { USERNAME, EMAIL, PHONE, PASSWORD, PIN }

public data class EntryDetailUiState(
    val loading: Boolean = true,
    val service: String = "",
    val username: String? = null,
    val email: String? = null,
    val phone: String? = null,
    /** Whether the entry has a password / a PIN: the row is shown only when filled. */
    val hasPassword: Boolean = false,
    val hasPin: Boolean = false,
    /** The password, ONLY while revealed; null while masked (the screen then shows 12 fixed dots). */
    val revealedPassword: String? = null,
    /** The PIN, ONLY while revealed; null while masked (the screen then shows 6 fixed dots). */
    val revealedPin: String? = null,
    val showDeleteDialog: Boolean = false,
    val deleting: Boolean = false,
) {
    val passwordMasked: Boolean get() = revealedPassword == null
    val pinMasked: Boolean get() = revealedPin == null

    // Never let a revealed password or PIN reach a log or crash report through toString().
    override fun toString(): String =
        "EntryDetailUiState(loading=$loading, masked=$passwordMasked/$pinMasked, <redacted>)"
}

public sealed interface EntryDetailEvent {
    /** Reveal / mask the password. */
    public data object ToggleReveal : EntryDetailEvent

    /** Reveal / mask the PIN (independent of the password). */
    public data object TogglePinReveal : EntryDetailEvent

    /** The screen is no longer visible (navigated away or backgrounded): mask everything again. */
    public data object ScreenHidden : EntryDetailEvent
    public data class Copy(val field: DetailField) : EntryDetailEvent
    public data object DeleteClicked : EntryDetailEvent
    public data object DeleteConfirmed : EntryDetailEvent
    public data object DeleteDismissed : EntryDetailEvent
}

public sealed interface EntryDetailEffect {
    public data object Copied : EntryDetailEffect
    public data object Deleted : EntryDetailEffect
    public data object DeleteFailed : EntryDetailEffect

    /** The entry no longer exists (deleted elsewhere): leave the screen. */
    public data object Gone : EntryDetailEffect
}

/**
 * Follows the entry through the list flow (so it refreshes after an edit and notices a delete).
 * The full entry stays inside the ViewModel; the UI state carries the password only while revealed.
 */
public class EntryDetailViewModel internal constructor(
    private val entryId: Long,
    private val entries: EntryStore,
    private val clipboard: SensitiveClipboard,
) : ViewModel() {

    private var entry: Entry? = null
    private var revealed = false
    private var pinRevealed = false
    private var deleteStarted = false

    private val _state = MutableStateFlow(EntryDetailUiState())
    public val state: StateFlow<EntryDetailUiState> = _state.asStateFlow()

    private val _effects = Channel<EntryDetailEffect>(Channel.BUFFERED)
    public val effects: Flow<EntryDetailEffect> = _effects.receiveAsFlow()

    init {
        viewModelScope.launch {
            flow { emitAll(entries.observeEntries(SortMode.ALPHA_ASC)) } // order irrelevant: one entry is picked
                .map { list -> list.firstOrNull { it.id == entryId } }
                .catch { e -> if (e !is VaultLockedException) _effects.send(EntryDetailEffect.Gone) }
                .collect { current ->
                    entry = current
                    when {
                        current != null -> publish()
                        !deleteStarted -> _effects.send(EntryDetailEffect.Gone)
                    }
                }
        }
    }

    public fun onEvent(event: EntryDetailEvent) {
        when (event) {
            EntryDetailEvent.ToggleReveal -> {
                revealed = !revealed
                publish()
            }
            EntryDetailEvent.TogglePinReveal -> {
                pinRevealed = !pinRevealed
                publish()
            }
            EntryDetailEvent.ScreenHidden -> {
                revealed = false
                pinRevealed = false
                publish()
            }
            is EntryDetailEvent.Copy -> copy(event.field)
            EntryDetailEvent.DeleteClicked -> _state.update { it.copy(showDeleteDialog = true) }
            EntryDetailEvent.DeleteDismissed -> _state.update { it.copy(showDeleteDialog = false) }
            EntryDetailEvent.DeleteConfirmed -> delete()
        }
    }

    private fun copy(field: DetailField) {
        val e = entry ?: return
        val value = when (field) {
            DetailField.USERNAME -> e.username
            DetailField.EMAIL -> e.email
            DetailField.PHONE -> e.phone
            DetailField.PASSWORD -> e.password
            DetailField.PIN -> e.pin
        } ?: return
        // Every field is copied as sensitive and auto-cleared: identities are private too.
        clipboard.copySensitive(CLIP_LABEL, value)
        _effects.trySend(EntryDetailEffect.Copied)
    }

    private fun delete() {
        if (deleteStarted) return
        deleteStarted = true
        _state.update { it.copy(showDeleteDialog = false, deleting = true) }
        viewModelScope.launch {
            val ok = try {
                entries.delete(entryId)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: VaultLockedException) {
                return@launch // the nav guard is leaving this screen
            } catch (e: Exception) {
                false
            }
            if (ok) {
                _effects.send(EntryDetailEffect.Deleted)
            } else {
                deleteStarted = false
                _state.update { it.copy(deleting = false) }
                _effects.send(EntryDetailEffect.DeleteFailed)
            }
        }
    }

    private fun publish() {
        val e = entry ?: return
        _state.update {
            it.copy(
                loading = false,
                service = e.service,
                username = e.username,
                email = e.email,
                phone = e.phone,
                hasPassword = e.password != null,
                hasPin = e.pin != null,
                revealedPassword = e.password.takeIf { revealed },
                revealedPin = e.pin.takeIf { pinRevealed },
            )
        }
    }

    public companion object {
        /** Clip label; not user-facing and carries no secret. */
        internal const val CLIP_LABEL: String = "Password Storage"

        public fun factory(container: AppContainer, entryId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer { EntryDetailViewModel(entryId, container.entryRepository, container.clipboardGuard) }
        }
    }
}
