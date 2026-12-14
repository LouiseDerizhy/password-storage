package com.nikola.passwordstorage.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nikola.passwordstorage.AppContainer
import com.nikola.passwordstorage.data.repo.EntryStore
import com.nikola.passwordstorage.data.repo.VaultLockedException
import com.nikola.passwordstorage.domain.Entry
import com.nikola.passwordstorage.domain.SortMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One list row. Deliberately has no password: the list never holds one. */
public data class EntryRow(val id: Long, val service: String, val secondary: String?)

public data class VaultListUiState(
    val loading: Boolean = true,
    val rows: List<EntryRow> = emptyList(),
    val loadFailed: Boolean = false,
) {
    val isEmpty: Boolean get() = !loading && !loadFailed && rows.isEmpty()
}

public class VaultListViewModel internal constructor(
    private val entries: EntryStore,
) : ViewModel() {

    private val _state = MutableStateFlow(VaultListUiState())
    public val state: StateFlow<VaultListUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            // observeEntries() throws right away when locked, so build it inside the flow.
            // Sort-mode selection arrives with the list UI step (v2 §2); until then A → Z as before.
            flow { emitAll(entries.observeEntries(SortMode.ALPHA_ASC)) }
                .map { list -> list.map(::toRow) }
                .catch { e ->
                    // Locked: the nav guard is already leaving this screen; show nothing.
                    if (e !is VaultLockedException) _state.update { it.copy(loading = false, loadFailed = true) }
                }
                .collect { rows -> _state.update { it.copy(loading = false, loadFailed = false, rows = rows) } }
        }
    }

    public companion object {
        /** Secondary line: first non-empty of username → email → phone. */
        internal fun toRow(entry: Entry): EntryRow =
            EntryRow(entry.id, entry.service, entry.username ?: entry.email ?: entry.phone)

        public fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory { initializer { VaultListViewModel(container.entryRepository) } }
    }
}
