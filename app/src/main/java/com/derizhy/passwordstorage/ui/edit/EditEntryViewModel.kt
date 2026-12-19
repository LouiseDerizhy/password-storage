package com.derizhy.passwordstorage.ui.edit

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.derizhy.passwordstorage.AppContainer
import com.derizhy.passwordstorage.data.repo.EntryStore
import com.derizhy.passwordstorage.data.repo.VaultLockedException
import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.EntryDraft
import com.derizhy.passwordstorage.domain.EntryField
import com.derizhy.passwordstorage.domain.EntryValidator
import com.derizhy.passwordstorage.domain.ValidatedEntry
import com.derizhy.passwordstorage.domain.ValidationError
import com.derizhy.passwordstorage.domain.ValidationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The six editable inputs. */
public enum class EditField { SERVICE, USERNAME, EMAIL, PHONE, PASSWORD, PIN }

public data class EditEntryUiState(
    val isNew: Boolean,
    val loading: Boolean = !isNew,
    val draft: EntryDraft = EMPTY_DRAFT,
    /** Only errors the user should see now (fields they have left), keyed by where they show. */
    val visibleErrors: Map<EntryField, ValidationError> = emptyMap(),
    val canSave: Boolean = false,
    val saving: Boolean = false,
    val showDiscardDialog: Boolean = false,
)

public sealed interface EditEntryEvent {
    public data class Changed(val field: EditField, val value: String) : EditEntryEvent
    public data class FocusLost(val field: EditField) : EditEntryEvent
    public data object Save : EditEntryEvent
    public data object BackRequested : EditEntryEvent
    public data object DiscardConfirmed : EditEntryEvent
    public data object DiscardDismissed : EditEntryEvent
}

public sealed interface EditEntryEffect {
    /** Saved: leave the screen. */
    public data object Saved : EditEntryEffect

    /** Leave without saving (nothing changed, discard confirmed, or the entry is gone). */
    public data object Close : EditEntryEffect
    public data object SaveFailed : EditEntryEffect
}

internal val EMPTY_DRAFT = EntryDraft(service = "", username = "", email = "", phone = "", password = "", pin = "")

/**
 * Add ([entryId] == null) or edit. Validation per data-and-validation.md via [EntryValidator]:
 * - a field's error shows only after the user has left that field once (then it follows live);
 *   the identity message shows once any of username/email/phone has been left, and the
 *   "password or PIN" message once either of those has been left;
 * - Save is enabled only when valid and, when editing, when the stored values would change;
 * - leaving with edits asks "Discard changes?".
 */
public class EditEntryViewModel internal constructor(
    private val entryId: Long?,
    private val entries: EntryStore,
) : ViewModel() {

    private var initialDraft: EntryDraft = EMPTY_DRAFT
    private var original: ValidatedEntry? = null
    private val touched = mutableSetOf<EntryField>()
    private var finished = false

    private val _state = MutableStateFlow(EditEntryUiState(isNew = entryId == null))
    public val state: StateFlow<EditEntryUiState> = _state.asStateFlow()

    private val _effects = Channel<EditEntryEffect>(Channel.BUFFERED)
    public val effects: Flow<EditEntryEffect> = _effects.receiveAsFlow()

    init {
        if (entryId != null) {
            viewModelScope.launch {
                val entry = try {
                    entries.getById(entryId)
                } catch (e: VaultLockedException) {
                    return@launch
                }
                if (entry == null) {
                    _effects.send(EditEntryEffect.Close)
                    return@launch
                }
                initialDraft = entry.toDraft()
                original = entry.toValidated()
                _state.update { it.copy(loading = false, draft = initialDraft) }
                recompute()
            }
        }
    }

    public fun onEvent(event: EditEntryEvent) {
        when (event) {
            is EditEntryEvent.Changed -> {
                _state.update { it.copy(draft = it.draft.with(event.field, event.value)) }
                recompute()
            }
            is EditEntryEvent.FocusLost -> {
                touched += event.field.entryField()
                if (event.field in IDENTITY_FIELDS) touched += EntryField.IDENTITY
                if (event.field in SECRET_FIELDS) touched += EntryField.SECRET
                recompute()
            }
            EditEntryEvent.Save -> save()
            EditEntryEvent.BackRequested -> {
                if (finished) return
                if (isDirty()) {
                    _state.update { it.copy(showDiscardDialog = true) }
                } else {
                    close()
                }
            }
            EditEntryEvent.DiscardConfirmed -> {
                _state.update { it.copy(showDiscardDialog = false) }
                close()
            }
            EditEntryEvent.DiscardDismissed -> _state.update { it.copy(showDiscardDialog = false) }
        }
    }

    private fun save() {
        val s = _state.value
        if (!s.canSave || finished) return
        val valid = (EntryValidator.validate(s.draft) as? ValidationResult.Valid)?.entry ?: return
        _state.update { it.copy(saving = true, canSave = false) }
        viewModelScope.launch {
            val ok = try {
                if (entryId == null) {
                    entries.insert(valid)
                    true
                } else {
                    entries.update(entryId, valid)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: VaultLockedException) {
                return@launch // locked meanwhile; the nav guard is leaving this screen
            } catch (e: Exception) {
                false
            }
            if (ok) {
                finished = true
                _effects.send(EditEntryEffect.Saved)
            } else {
                _state.update { it.copy(saving = false) }
                recompute()
                _effects.send(EditEntryEffect.SaveFailed)
            }
        }
    }

    private fun close() {
        finished = true
        _effects.trySend(EditEntryEffect.Close)
    }

    private fun isDirty(): Boolean = _state.value.draft != initialDraft

    private fun recompute() {
        _state.update { s ->
            val result = EntryValidator.validate(s.draft)
            val errors = (result as? ValidationResult.Invalid)?.errors.orEmpty()
            val valid = (result as? ValidationResult.Valid)?.entry
            val changed = s.isNew || (valid != null && valid != original)
            s.copy(
                visibleErrors = errors.filterKeys { it in touched },
                canSave = valid != null && changed && !s.saving && !s.loading,
            )
        }
    }

    public companion object {
        private val IDENTITY_FIELDS = setOf(EditField.USERNAME, EditField.EMAIL, EditField.PHONE)
        private val SECRET_FIELDS = setOf(EditField.PASSWORD, EditField.PIN)

        /** Route argument value meaning "add". */
        public const val NEW_ENTRY_ID: Long = -1L

        public fun factory(container: AppContainer, entryId: Long): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                EditEntryViewModel(entryId.takeIf { it != NEW_ENTRY_ID }, container.entryRepository)
            }
        }
    }
}

private fun EditField.entryField(): EntryField = when (this) {
    EditField.SERVICE -> EntryField.SERVICE
    EditField.USERNAME -> EntryField.USERNAME
    EditField.EMAIL -> EntryField.EMAIL
    EditField.PHONE -> EntryField.PHONE
    EditField.PASSWORD -> EntryField.PASSWORD
    EditField.PIN -> EntryField.PIN
}

private fun EntryDraft.with(field: EditField, value: String): EntryDraft = when (field) {
    EditField.SERVICE -> copy(service = value)
    EditField.USERNAME -> copy(username = value)
    EditField.EMAIL -> copy(email = value)
    EditField.PHONE -> copy(phone = value)
    EditField.PASSWORD -> copy(password = value) // never trimmed or changed
    EditField.PIN -> copy(pin = value) // never trimmed or changed
}

private fun Entry.toDraft() = EntryDraft(
    service = service,
    username = username.orEmpty(),
    email = email.orEmpty(),
    phone = phone.orEmpty(),
    password = password.orEmpty(),
    pin = pin.orEmpty(),
)

private fun Entry.toValidated() = ValidatedEntry(service, username, email, phone, password, pin)
