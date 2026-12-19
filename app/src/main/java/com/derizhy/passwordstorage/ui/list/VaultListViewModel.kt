package com.derizhy.passwordstorage.ui.list

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.derizhy.passwordstorage.AppContainer
import com.derizhy.passwordstorage.data.prefs.SortModeStore
import com.derizhy.passwordstorage.data.repo.EntryStore
import com.derizhy.passwordstorage.data.repo.VaultLockedException
import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.ServiceMatcher
import com.derizhy.passwordstorage.domain.SortMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One list row. Deliberately has no password: the list never holds one. [highlight] is the part of
 * [service] matching the search query (`start until end`), shown in SemiBold; null when not searching.
 */
public data class EntryRow(
    val id: Long,
    val service: String,
    val secondary: String?,
    val highlight: IntRange? = null,
)

public data class VaultListUiState(
    val loading: Boolean = true,
    /** The rows shown: the whole vault, or only the matches while a query is applied. */
    val rows: List<EntryRow> = emptyList(),
    val loadFailed: Boolean = false,
    val sortMode: SortMode = SortMode.ALPHA_ASC,
    /** Entries in the vault, filtered or not. */
    val totalCount: Int = 0,
    /** The top bar is the search field. */
    val searchActive: Boolean = false,
    /** What is in the search field (updates on every keystroke). */
    val query: String = "",
    /** The query [rows] are filtered by: [query] after the 150 ms debounce (at once when cleared). */
    val appliedQuery: String = "",
) {
    /** A non-blank query is applied: [rows] are only the matches. */
    val filtering: Boolean get() = appliedQuery.isNotBlank()

    val isEmpty: Boolean get() = !loading && !loadFailed && totalCount == 0

    /** The vault has entries but none match the query. */
    val noResults: Boolean get() = !loading && !loadFailed && totalCount > 0 && filtering && rows.isEmpty()

    /**
     * Drag handles and Move up / Move down exist only in Custom order (v2-features.md §2), and never
     * while filtering: reordering a filtered subset is ambiguous (v4-search.md §2).
     */
    val reorderable: Boolean get() = sortMode == SortMode.CUSTOM && !filtering

    /** "Clear search to reorder" under the search bar. */
    val showClearToReorder: Boolean get() = sortMode == SortMode.CUSTOM && filtering

    // The query and service names stay out of logs and crash reports (v4-search.md §3).
    override fun toString(): String =
        "VaultListUiState(loading=$loading, rows=${rows.size}/$totalCount, mode=$sortMode, " +
            "search=$searchActive, filtering=$filtering, <redacted>)"
}

public sealed interface VaultListEvent {
    public data class SelectSort(val mode: SortMode) : VaultListEvent

    /** Search button: the top bar becomes the search field. */
    public data object OpenSearch : VaultListEvent

    /** Back arrow / system back while searching: clears the query and closes search. */
    public data object CloseSearch : VaultListEvent

    /** Every keystroke and the clear (×) button (""). */
    public data class QueryChanged(val query: String) : VaultListEvent {
        override fun toString(): String = "QueryChanged(<redacted>)"
    }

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
 *
 * Search (v4-search.md): the query lives only here, in memory. The whole list ([allRows], in the
 * current sort order) is filtered with [ServiceMatcher] after a 150 ms debounce, so the order always
 * comes from the one database query. Reordering is off while filtering, and a drop always persists
 * the whole list, never a filtered subset. Locking clears the query and closes search.
 */
public class VaultListViewModel internal constructor(
    private val entries: EntryStore,
    private val sortModes: SortModeStore,
) : ViewModel() {

    private val _state = MutableStateFlow(VaultListUiState())
    public val state: StateFlow<VaultListUiState> = _state.asStateFlow()

    private val _messages = Channel<VaultListMessage>(Channel.BUFFERED)
    public val messages: Flow<VaultListMessage> = _messages.receiveAsFlow()

    /** The whole vault in the current sort order, including in-memory drag moves. */
    private var allRows: List<EntryRow> = emptyList()

    private val queryInput = MutableStateFlow("")

    /** Order when the current drag started; null when not dragging. */
    private var dragStartOrder: List<EntryRow>? = null

    /** Latest database rows received while dragging or writing; applied when that ends. */
    private var heldRows: List<EntryRow>? = null
    private var writing = false

    init {
        observeRows()
        observeQuery()
    }

    @OptIn(FlowPreview::class)
    private fun observeQuery() {
        viewModelScope.launch {
            queryInput
                // Clearing applies at once; typing waits until it pauses.
                .debounce { q -> if (q.isBlank()) 0L else SEARCH_DEBOUNCE_MILLIS }
                .collect { q ->
                    _state.update { it.copy(appliedQuery = q) }
                    publishRows()
                }
        }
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
                    if (e is VaultLockedException) {
                        // Locked: the nav guard is already leaving this screen. Forget the search.
                        clearSearch()
                    } else {
                        _state.update { it.copy(loading = false, loadFailed = true) }
                    }
                }
                .collect(::onRowsFromDatabase)
        }
    }

    private fun onRowsFromDatabase(rows: List<EntryRow>) {
        if (dragStartOrder != null || writing) {
            heldRows = rows
            return
        }
        setAllRows(rows)
    }

    private fun setAllRows(rows: List<EntryRow>) {
        allRows = rows
        _state.update { it.copy(loading = false, loadFailed = false) }
        publishRows()
    }

    /** Shows [allRows], filtered by the applied query when there is one. */
    private fun publishRows() {
        _state.update { s ->
            val q = s.appliedQuery
            val shown = if (q.isBlank()) {
                allRows
            } else {
                allRows.filter { ServiceMatcher.matches(it.service, q) }
                    .map { it.copy(highlight = ServiceMatcher.highlightRange(it.service, q)) }
            }
            s.copy(rows = shown, totalCount = allRows.size)
        }
    }

    private fun clearSearch() {
        queryInput.value = ""
        _state.update { it.copy(searchActive = false, query = "", appliedQuery = "") }
        publishRows()
    }

    public fun onEvent(event: VaultListEvent) {
        when (event) {
            is VaultListEvent.SelectSort -> viewModelScope.launch { sortModes.setMode(event.mode) }
            VaultListEvent.OpenSearch -> _state.update { it.copy(searchActive = true) }
            VaultListEvent.CloseSearch -> clearSearch()
            is VaultListEvent.QueryChanged -> {
                _state.update { it.copy(query = event.query) }
                queryInput.value = event.query
            }
            VaultListEvent.DragStarted -> if (_state.value.reorderable && !writing) {
                dragStartOrder = allRows
            }
            is VaultListEvent.Move -> if (dragStartOrder != null && !_state.value.filtering) {
                val from = allRows.indexOfFirst { it.id == event.fromId }
                val to = allRows.indexOfFirst { it.id == event.toId }
                if (from >= 0 && to >= 0) {
                    allRows = allRows.moved(from, to)
                    publishRows()
                }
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
        val rows = allRows
        val from = rows.indexOfFirst { it.id == id }
        val to = from + delta
        if (from < 0 || to !in rows.indices) return
        allRows = rows.moved(from, to)
        publishRows()
        persistIfChanged(rows)
    }

    /**
     * Writes the current whole order ([allRows], never the filtered rows) once if it differs from
     * [before]; reverts to [before] on failure.
     */
    private fun persistIfChanged(before: List<EntryRow>) {
        val after = allRows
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
                allRows = before
                publishRows()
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
        setAllRows(held)
    }

    public companion object {
        /** v4-search.md §1. */
        public const val SEARCH_DEBOUNCE_MILLIS: Long = 150L

        /** Secondary line: first non-empty of username → email → phone. */
        internal fun toRow(entry: Entry): EntryRow =
            EntryRow(entry.id, entry.service, entry.username ?: entry.email ?: entry.phone)

        private fun <T> List<T>.moved(from: Int, to: Int): List<T> =
            toMutableList().apply { add(to, removeAt(from)) }

        public fun factory(container: AppContainer): ViewModelProvider.Factory =
            viewModelFactory { initializer { VaultListViewModel(container.entryRepository, container.sortModeStore) } }
    }
}
