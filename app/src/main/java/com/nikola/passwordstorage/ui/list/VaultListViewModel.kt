package com.nikola.passwordstorage.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nikola.passwordstorage.AppContainer
import com.nikola.passwordstorage.data.prefs.SortModeStore
import com.nikola.passwordstorage.data.repo.EntryStore
import com.nikola.passwordstorage.data.repo.VaultLockedException
import com.nikola.passwordstorage.domain.Entry
import com.nikola.passwordstorage.domain.SortMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One list row. Deliberately has no password: the list never holds one. */
public data class EntryRow(val id: Long, val service: String, val secondary: String?)

public data class VaultListUiState(
    val loading: Boolean = true,
    val rows: List<EntryRow> = emptyList(),
    val loadFailed: Boolean = false,
    val sortMode: SortMode = SortMode.ALPHA_ASC,
) {
    val isEmpty: Boolean get() = !loading && !loadFailed && rows.isEmpty()

    /** Drag handles and Move up / Move down exist only in Custom order (v2-features.md §2). */
    val reorderable: Boolean get() = sortMode == SortMode.CUSTOM
}

public sealed interface VaultListEvent {
    public data class SelectSort(val mode: SortMode) : VaultListEvent
    public data object DragStarted : VaultListEvent

    /** During a drag: move row [fromId] to the position of row [toId]. In memory only. */
    public data class Move(val fromId: Long, val toId: Long) : VaultListEvent

    /** Drop: persists the new order once, if it changed. */
    public data object DragEnded : VaultListEvent

    /** Accessibility actions: one step, persisted immediately. */
    public data class MoveUp(val id: Long) : VaultListEvent
    public data class MoveDown(val id: Long) : VaultListEvent
}

/** One-shot messages shown as a Snackbar. */
public sealed interface VaultListMessage {
    public data object ReorderFailed : VaultListMessage
}

/**
 * The vault list in the persisted [SortMode]. In Custom mode a drag reorders only the in-memory
 * rows; the drop writes the whole order once, in one transaction ([EntryStore.reorder]). Database
 * emissions that arrive mid-drag are held back so they cannot yank the row from under the finger.
 */
public class VaultListViewModel internal constructor(
    private val entries: EntryStore,
    private val sortModes: SortModeStore,
) : ViewModel() {

    private val _state = MutableStateFlow(VaultListUiState())
    public val state: StateFlow<VaultListUiState> = _state.asStateFlow()

    private val _messages = Channel<VaultListMessage>(Channel.BUFFERED)
    public val messages: Flow<VaultListMessage> = _messages.receiveAsFlow()

    /** Order when the current drag started; null when not dragging. */
    private var dragStartOrder: List<EntryRow>? = null

    /** Latest database rows received while dragging or writing; applied when that ends. */
    private var heldRows: List<EntryRow>? = null
    private var writing = false

    init {
        observeRows()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeRows() {
        viewModelScope.launch {
            sortModes.mode
                .onEach { mode -> _state.update { it.copy(sortMode = mode) } }
                .flatMapLatest { mode ->
                    // observeEntries() throws right away when locked, so build it inside the flow.
                    flow { emitAll(entries.observeEntries(mode)) }
                }
                .map { list -> list.map(::toRow) }
                .catch { e ->
                    // Locked: the nav guard is already leaving this screen; show nothing.
                    if (e !is VaultLockedException) _state.update { it.copy(loading = false, loadFailed = true) }
                }
                .collect(::onRowsFromDatabase)
        }
    }

    private fun onRowsFromDatabase(rows: List<EntryRow>) {
        if (dragStartOrder != null || writing) {
            heldRows = rows
            return
        }
        _state.update { it.copy(loading = false, loadFailed = false, rows = rows) }
    }

    public fun onEvent(event: VaultListEvent) {
        when (event) {
            is VaultListEvent.SelectSort -> viewModelScope.launch { sortModes.setMode(event.mode) }
            VaultListEvent.DragStarted -> if (_state.value.reorderable && !writing) {
                dragStartOrder = _state.value.rows
            }
            is VaultListEvent.Move -> if (dragStartOrder != null) {
                val rows = _state.value.rows
                val from = rows.indexOfFirst { it.id == event.fromId }
                val to = rows.indexOfFirst { it.id == event.toId }
                if (from >= 0 && to >= 0) _state.update { it.copy(rows = rows.moved(from, to)) }
            }
            VaultListEvent.DragEnded -> {
                val before = dragStartOrder ?: return
                dragStartOrder = null
                persistIfChanged(before)
            }
            is VaultListEvent.MoveUp -> step(event.id, -1)
            is VaultListEvent.MoveDown -> step(event.id, +1)
        }
    }

    private fun step(id: Long, delta: Int) {
        if (!_state.value.reorderable || dragStartOrder != null || writing) return
        val rows = _state.value.rows
        val from = rows.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in rows.indices) return
        _state.update { it.copy(rows = rows.moved(from, to)) }
        persistIfChanged(rows)
    }

    /** Writes the current order once if it differs from [before]; reverts to [before] on failure. */
    private fun persistIfChanged(before: List<EntryRow>) {
        val after = _state.value.rows
        if (after.map { it.id } == before.map { it.id }) {
            releaseHeldRows()
            return
        }
        writing = true
        viewModelScope.launch {
            try {
                entries.reorder(after.map { it.id })
                // The written order is what the database now holds; anything held is older.
                heldRows = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: VaultLockedException) {
                heldRows = null // Locked meanwhile; the nav guard takes over.
            } catch (e: Exception) {
                _state.update { it.copy(rows = before) }
                _messages.send(VaultListMessage.ReorderFailed)
            } finally {
                writing = false
            }
            releaseHeldRows()
        }
    }

    private fun releaseHeldRows() {
        val held = heldRows ?: return
        heldRows = null
        _state.update { it.copy(loading = false, loadFailed = false, rows = held) }
    }

    public companion object {
        /** Secondary line: first non-empty of username → email → phone. */
        internal fun toRow(entry: Entry): EntryRow =
            EntryRow(entry.id, entry.service, entry.username ?: entry.email ?: entry.phone)

        private fun <T> List<T>.moved(from: Int, to: Int): List<T> =
            toMutableList().apply { add(to, removeAt(from)) }

        public fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory { initializer { VaultListViewModel(container.entryRepository, container.sortModeStore) } }
    }
}
