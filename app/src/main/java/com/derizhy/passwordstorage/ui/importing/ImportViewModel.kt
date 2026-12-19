package com.derizhy.passwordstorage.ui.importing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.derizhy.passwordstorage.AppContainer
import com.derizhy.passwordstorage.core.backup.BackupCrypto
import com.derizhy.passwordstorage.core.backup.BackupError
import com.derizhy.passwordstorage.core.backup.DecryptResult
import com.derizhy.passwordstorage.core.backup.ImportExecutor
import com.derizhy.passwordstorage.core.backup.ImportFileError
import com.derizhy.passwordstorage.core.backup.ImportHandoff
import com.derizhy.passwordstorage.core.backup.ImportMode
import com.derizhy.passwordstorage.core.backup.ImportPlan
import com.derizhy.passwordstorage.core.backup.ImportPlanner
import com.derizhy.passwordstorage.core.backup.ParsedExport
import com.derizhy.passwordstorage.core.backup.PickedFile
import com.derizhy.passwordstorage.data.repo.EntryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** ChooseFile (none yet, or rejected) → Passphrase → Decrypting → Preview → Importing. */
public enum class ImportStep { ChooseFile, Passphrase, Decrypting, Preview, Importing }

/** Preview counts (v2-features.md §4.7). [current] = entries Replace would delete. */
public data class ImportCounts(
    val found: Int,
    val duplicates: Int,
    val invalid: Int,
    val current: Int,
    val mergeCount: Int,
    val replaceCount: Int,
)

public data class ImportUiState(
    val step: ImportStep = ImportStep.ChooseFile,
    val fileError: ImportFileError? = null,
    /** Held as String because it comes from a TextField (security.md §6: accepted limitation). */
    val passphrase: String = "",
    val message: ImportMessage? = null,
    val counts: ImportCounts? = null,
    val mode: ImportMode = ImportMode.MERGE,
    val confirmingReplace: Boolean = false,
) {
    val canOpen: Boolean get() = step == ImportStep.Passphrase && passphrase.isNotEmpty()

    /** Entries the chosen mode would write. */
    val importCount: Int
        get() = when (mode) {
            ImportMode.MERGE -> counts?.mergeCount ?: 0
            ImportMode.REPLACE -> counts?.replaceCount ?: 0
        }

    /** Replace with nothing valid would only delete: never allowed. */
    val canImport: Boolean get() = step == ImportStep.Preview && importCount > 0

    override fun toString(): String =
        "ImportUiState(step=$step, fileError=$fileError, message=$message, counts=$counts, mode=$mode)"
}

public enum class ImportMessage { WrongPassphraseOrDamaged, NotAnExport, NotEnoughMemory, ImportFailed }

public sealed interface ImportEvent {
    public data object ChooseFile : ImportEvent
    public data class PassphraseChanged(val value: String) : ImportEvent
    public data object Open : ImportEvent
    public data class ModeSelected(val mode: ImportMode) : ImportEvent
    public data object Import : ImportEvent
    public data object ConfirmReplace : ImportEvent
    public data object DismissReplace : ImportEvent
}

/**
 * v2-features.md §4 import flow, after the activity has read and checked the picked file
 * ([ImportHandoff]): passphrase → derive + decrypt (off main) → validate + preview → Merge or
 * Replace (Replace needs a second confirmation) → one DB transaction ([ImportExecutor]).
 *
 * The decrypted entries live only in this ViewModel's plans and are dropped when it is cleared;
 * locking clears the back stack, so it is cleared then too. A wrong passphrase has no lockout
 * (the file is not the vault).
 */
public class ImportViewModel internal constructor(
    private val handoff: ImportHandoff,
    private val crypto: BackupCrypto,
    private val entries: EntryStore,
    private val executor: ImportExecutor,
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ViewModel() {

    private var file: ParsedExport? = null
    private var plans: Map<ImportMode, ImportPlan> = emptyMap()

    private val _state = MutableStateFlow(ImportUiState())
    public val state: StateFlow<ImportUiState> = _state.asStateFlow()

    private val _done = Channel<Int>(Channel.CONFLATED)

    /** Emits the number of entries written once the transaction committed. */
    public val done: Flow<Int> = _done.receiveAsFlow()

    init {
        // Takes the file that opened this screen, and any file picked later via "Choose another file"
        // (if the picker returned before the app locked).
        viewModelScope.launch {
            handoff.pending.collect { pending ->
                if (pending == null || !_state.value.step.acceptsNewFile) return@collect
                handoff.take()?.let(::accept)
            }
        }
    }

    public fun onEvent(event: ImportEvent) {
        when (event) {
            ImportEvent.ChooseFile -> if (_state.value.step.acceptsNewFile) handoff.requestPick()
            is ImportEvent.PassphraseChanged -> if (_state.value.step == ImportStep.Passphrase) {
                _state.update { it.copy(passphrase = event.value, message = null) }
            }
            ImportEvent.Open -> open()
            is ImportEvent.ModeSelected -> if (_state.value.step == ImportStep.Preview) {
                _state.update { it.copy(mode = event.mode, message = null) }
            }
            ImportEvent.Import -> {
                val s = _state.value
                if (!s.canImport) return
                if (s.mode == ImportMode.REPLACE) _state.update { it.copy(confirmingReplace = true) } else write()
            }
            ImportEvent.ConfirmReplace -> if (_state.value.confirmingReplace) {
                _state.update { it.copy(confirmingReplace = false) }
                write()
            }
            ImportEvent.DismissReplace -> _state.update { it.copy(confirmingReplace = false) }
        }
    }

    private fun accept(picked: PickedFile) {
        when (picked) {
            is PickedFile.Ready -> {
                file = picked.file
                _state.value = ImportUiState(step = ImportStep.Passphrase)
            }
            is PickedFile.Rejected -> {
                file = null
                _state.value = ImportUiState(step = ImportStep.ChooseFile, fileError = picked.error)
            }
        }
    }

    private fun open() {
        val s = _state.value
        val parsed = file
        if (!s.canOpen || parsed == null) return
        val passphrase = s.passphrase.toCharArray()
        // Clear the field now: the String copy is dropped as early as possible.
        _state.update { it.copy(step = ImportStep.Decrypting, passphrase = "", message = null) }
        viewModelScope.launch {
            val outcome: Opened = try {
                withContext(workDispatcher) {
                    when (val r = crypto.decrypt(parsed, passphrase)) { // wipes passphrase
                        is DecryptResult.Failed -> Opened.Error(r.error.toMessage())
                        is DecryptResult.Success -> {
                            val current = entries.snapshot()
                            Opened.Plans(ImportMode.entries.associateWith { ImportPlanner.plan(r.payload, current, it, r.version) })
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Opened.Error(ImportMessage.ImportFailed)
            } finally {
                passphrase.fill('\u0000')
            }
            when (outcome) {
                is Opened.Error -> _state.update { it.copy(step = ImportStep.Passphrase, message = outcome.message) }
                is Opened.Plans -> {
                    plans = outcome.plans
                    file = null // The ciphertext is no longer needed.
                    val merge = outcome.plans.getValue(ImportMode.MERGE)
                    val replace = outcome.plans.getValue(ImportMode.REPLACE)
                    _state.update {
                        it.copy(
                            step = ImportStep.Preview,
                            mode = ImportMode.MERGE,
                            counts = ImportCounts(
                                found = merge.found,
                                duplicates = merge.duplicates,
                                invalid = merge.invalid,
                                current = merge.replacing,
                                mergeCount = merge.importing,
                                replaceCount = replace.importing,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun write() {
        val plan = plans[_state.value.mode] ?: return
        _state.update { it.copy(step = ImportStep.Importing, message = null) }
        viewModelScope.launch {
            val written = try {
                withContext(workDispatcher) { executor.execute(plan) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The transaction rolled back: nothing was changed.
                _state.update { it.copy(step = ImportStep.Preview, message = ImportMessage.ImportFailed) }
                return@launch
            }
            plans = emptyMap()
            _done.trySend(written)
        }
    }

    private sealed interface Opened {
        class Plans(val plans: Map<ImportMode, ImportPlan>) : Opened
        class Error(val message: ImportMessage) : Opened
    }

    override fun onCleared() {
        // The handoff is deliberately NOT cleared: when "Choose another file" backgrounds the app, the
        // new file is parked (activity onStart) before the lock tears this screen down, and must
        // survive to open the import screen again after unlock.
        file = null
        plans = emptyMap()
    }

    public companion object {
        private val ImportStep.acceptsNewFile: Boolean
            get() = this == ImportStep.ChooseFile || this == ImportStep.Passphrase

        private fun BackupError.toMessage(): ImportMessage = when (this) {
            BackupError.WrongPassphraseOrDamaged -> ImportMessage.WrongPassphraseOrDamaged
            BackupError.NotEnoughMemory -> ImportMessage.NotEnoughMemory
            BackupError.NotAnExport, BackupError.TooLarge, BackupError.NewerVersion, BackupError.BadKdfParams ->
                ImportMessage.NotAnExport
        }

        public fun factory(container: AppContainer): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                ImportViewModel(
                    handoff = container.importHandoff,
                    crypto = container.backupCrypto,
                    entries = container.entryRepository,
                    executor = container.importExecutor,
                )
            }
        }
    }
}
