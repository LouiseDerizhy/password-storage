package com.derizhy.passwordstorage.ui.list

import com.derizhy.passwordstorage.core.security.UnlockResult
import com.derizhy.passwordstorage.data.prefs.SortModeStore
import com.derizhy.passwordstorage.domain.SortMode
import com.derizhy.passwordstorage.domain.ValidatedEntry
import com.derizhy.passwordstorage.ui.FakeEntryStore
import com.derizhy.passwordstorage.ui.Vault
import com.derizhy.passwordstorage.ui.entry
import com.derizhy.passwordstorage.ui.memorySortModeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VaultListViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val pin = "11223344"
    private val vault = Vault(dispatcher.scheduler, setUp = true, correctPin = pin)
    private val sortModes: SortModeStore = memorySortModeStore()

    // Custom order (sortOrder) deliberately differs from A → Z.
    private val store = FakeEntryStore(
        listOf(
            entry(1, "instagram", username = "insta.me").copy(sortOrder = 0),
            entry(2, "Google", email = "a@example.com", updatedAt = 5).copy(sortOrder = 3),
            entry(3, "google", phone = "+628123456789", updatedAt = 9).copy(sortOrder = 1),
            entry(4, "Bank", username = "acct", email = "x@example.com", phone = "+6281234567").copy(sortOrder = 2),
        ),
    )

    private lateinit var vm: VaultListViewModel
    private val messages = mutableListOf<VaultListMessage>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.start(mode: SortMode = SortMode.ALPHA_ASC) {
        sortModes.setMode(mode)
        vault.manager.initialize()
        assertEquals(UnlockResult.Success, vault.manager.unlockWithPin(pin.toCharArray()))
        vm = VaultListViewModel(store, sortModes)
        backgroundScope.launch { vm.messages.toList(messages) }
        runCurrent()
    }

    private fun ids() = vm.state.value.rows.map { it.id }

    private fun TestScope.send(event: VaultListEvent) {
        vm.onEvent(event)
        runCurrent()
    }

    // ---- loading & rows ---------------------------------------------------------------------------

    @Test fun `rows keep the repository order and pick the first filled secondary line`() = runTest(dispatcher) {
        start()
        assertEquals(listOf(4L, 3L, 2L, 1L), ids())
        assertEquals(listOf("acct", "+628123456789", "a@example.com", "insta.me"), vm.state.value.rows.map { it.secondary })
        assertFalse(vm.state.value.loading)
        assertFalse(vm.state.value.isEmpty)
    }

    @Test fun `rows never carry passwords`() {
        val row = VaultListViewModel.toRow(entry(7, "Mail", username = "u", password = "hunter2"))
        assertFalse(row.toString().contains("hunter2"))
    }

    @Test fun `list follows changes`() = runTest(dispatcher) {
        start()
        store.remove(1)
        runCurrent()
        assertEquals(3, vm.state.value.rows.size)
    }

    @Test fun `empty vault shows the empty state`() = runTest(dispatcher) {
        listOf(1L, 2L, 3L, 4L).forEach(store::remove)
        start()
        assertTrue(vm.state.value.isEmpty)
    }

    @Test fun `locked store is not an error`() = runTest(dispatcher) {
        store.locked = true
        start()
        assertFalse(vm.state.value.loadFailed)
        assertTrue(vm.state.value.loading)
    }

    // ---- sort mode ---------------------------------------------------------------------------------

    @Test fun `starts in the persisted mode`() = runTest(dispatcher) {
        start(SortMode.CUSTOM)
        assertEquals(SortMode.CUSTOM, vm.state.value.sortMode)
        assertTrue(vm.state.value.reorderable)
        assertEquals(listOf(1L, 3L, 4L, 2L), ids())
    }

    @Test fun `switching mode re-queries in that order and persists it`() = runTest(dispatcher) {
        start()
        assertFalse(vm.state.value.reorderable)

        send(VaultListEvent.SelectSort(SortMode.ALPHA_DESC))
        assertEquals(SortMode.ALPHA_DESC, vm.state.value.sortMode)
        assertEquals(listOf(1L, 3L, 2L, 4L), ids())
        assertEquals(SortMode.ALPHA_DESC, sortModes.mode.first())

        send(VaultListEvent.SelectSort(SortMode.CUSTOM))
        assertEquals(listOf(1L, 3L, 4L, 2L), ids())
        assertTrue(vm.state.value.reorderable)
        assertEquals(SortMode.CUSTOM, sortModes.mode.first())
    }

    // ---- drag and drop -------------------------------------------------------------------------------

    @Test fun `a drop with several moves writes exactly once, with the final order`() = runTest(dispatcher) {
        start(SortMode.CUSTOM) // 1, 3, 4, 2
        send(VaultListEvent.DragStarted)
        send(VaultListEvent.Move(fromId = 1, toId = 3)) // 3, 1, 4, 2
        send(VaultListEvent.Move(fromId = 1, toId = 4)) // 3, 4, 1, 2
        send(VaultListEvent.Move(fromId = 1, toId = 2)) // 3, 4, 2, 1
        assertEquals(listOf(3L, 4L, 2L, 1L), ids())
        assertTrue("no DB writes during the drag", store.reorders.isEmpty())

        send(VaultListEvent.DragEnded)
        assertEquals(listOf(listOf(3L, 4L, 2L, 1L)), store.reorders)
        assertEquals(listOf(3L, 4L, 2L, 1L), ids())
    }

    @Test fun `moving down then up again writes nothing`() = runTest(dispatcher) {
        start(SortMode.CUSTOM)
        send(VaultListEvent.DragStarted)
        send(VaultListEvent.Move(fromId = 1, toId = 3))
        send(VaultListEvent.Move(fromId = 1, toId = 3))
        send(VaultListEvent.DragEnded)
        assertTrue(store.reorders.isEmpty())
        assertEquals(listOf(1L, 3L, 4L, 2L), ids())
    }

    @Test fun `two drops are two writes`() = runTest(dispatcher) {
        start(SortMode.CUSTOM)
        repeat(2) {
            send(VaultListEvent.DragStarted)
            send(VaultListEvent.Move(fromId = 1, toId = 2))
            send(VaultListEvent.DragEnded)
        }
        assertEquals(2, store.reorders.size)
    }

    @Test fun `database updates during a drag do not overwrite the in-memory order`() = runTest(dispatcher) {
        start(SortMode.CUSTOM)
        send(VaultListEvent.DragStarted)
        send(VaultListEvent.Move(fromId = 1, toId = 2)) // 3, 4, 2, 1
        store.remove(4) // e.g. an emission arriving mid-drag
        runCurrent()
        assertEquals(listOf(3L, 4L, 2L, 1L), ids())
    }

    @Test fun `held update is applied after a drop that changed nothing`() = runTest(dispatcher) {
        start(SortMode.CUSTOM)
        send(VaultListEvent.DragStarted)
        store.remove(4)
        runCurrent()
        assertEquals(4, ids().size)
        send(VaultListEvent.DragEnded)
        assertEquals(listOf(1L, 3L, 2L), ids())
    }

    @Test fun `moves are ignored outside Custom mode`() = runTest(dispatcher) {
        start(SortMode.ALPHA_ASC)
        val before = ids()
        send(VaultListEvent.DragStarted)
        send(VaultListEvent.Move(fromId = 4, toId = 1))
        send(VaultListEvent.DragEnded)
        send(VaultListEvent.MoveDown(4))
        assertEquals(before, ids())
        assertTrue(store.reorders.isEmpty())
    }

    @Test fun `a failed write reverts the order and reports it`() = runTest(dispatcher) {
        start(SortMode.CUSTOM)
        store.failWrites = true
        send(VaultListEvent.DragStarted)
        send(VaultListEvent.Move(fromId = 1, toId = 2))
        send(VaultListEvent.DragEnded)
        assertEquals(listOf(1L, 3L, 4L, 2L), ids())
        assertEquals(listOf<VaultListMessage>(VaultListMessage.ReorderFailed), messages)
    }

    // ---- accessibility actions ------------------------------------------------------------------------

    @Test fun `move up and move down write once each`() = runTest(dispatcher) {
        start(SortMode.CUSTOM) // 1, 3, 4, 2
        send(VaultListEvent.MoveUp(4))
        assertEquals(listOf(1L, 4L, 3L, 2L), ids())
        send(VaultListEvent.MoveDown(1))
        assertEquals(listOf(4L, 1L, 3L, 2L), ids())
        assertEquals(listOf(listOf(1L, 4L, 3L, 2L), listOf(4L, 1L, 3L, 2L)), store.reorders)
    }

    @Test fun `move up on the first row and move down on the last do nothing`() = runTest(dispatcher) {
        start(SortMode.CUSTOM)
        send(VaultListEvent.MoveUp(1))
        send(VaultListEvent.MoveDown(2))
        send(VaultListEvent.MoveUp(999))
        assertEquals(listOf(1L, 3L, 4L, 2L), ids())
        assertTrue(store.reorders.isEmpty())
    }

    // ---- search (v4-search.md) ---------------------------------------------------------------------

    /** Types [query] and lets the 150 ms debounce pass. */
    private fun TestScope.search(query: String) {
        vm.onEvent(VaultListEvent.OpenSearch)
        vm.onEvent(VaultListEvent.QueryChanged(query))
        advanceTimeBy(VaultListViewModel.SEARCH_DEBOUNCE_MILLIS)
        runCurrent()
    }

    @Test fun `search starts closed with no filter`() = runTest(dispatcher) {
        start()
        with(vm.state.value) {
            assertFalse(searchActive)
            assertEquals("", query)
            assertFalse(filtering)
        }
    }

    @Test fun `filter keeps the A to Z order`() = runTest(dispatcher) {
        start(SortMode.ALPHA_ASC)
        search("g") // instagram, Google, google; not Bank
        assertEquals(listOf(3L, 2L, 1L), ids())
    }

    @Test fun `filter keeps the Z to A order`() = runTest(dispatcher) {
        start(SortMode.ALPHA_DESC)
        search("g")
        assertEquals(listOf(1L, 3L, 2L), ids())
    }

    @Test fun `filter keeps the Custom order`() = runTest(dispatcher) {
        start(SortMode.CUSTOM) // 1, 3, 4, 2
        search("o") // Google, google
        assertEquals(listOf(3L, 2L), ids())
    }

    @Test fun `switching sort mode while filtering keeps the filter`() = runTest(dispatcher) {
        start(SortMode.ALPHA_ASC)
        search("g")
        send(VaultListEvent.SelectSort(SortMode.ALPHA_DESC))
        assertEquals(listOf(1L, 3L, 2L), ids())
    }

    @Test fun `filter is case- and accent-insensitive and service-only`() = runTest(dispatcher) {
        start()
        store.insert(ValidatedEntry("Café", "barista", null, null, "pw"))
        runCurrent()
        search("CAFE")
        assertEquals(listOf("Café"), vm.state.value.rows.map { it.service })
        search("acct") // a username: not searched
        assertTrue(vm.state.value.rows.isEmpty())
        search("x@example") // an email: not searched
        assertTrue(vm.state.value.rows.isEmpty())
    }

    @Test fun `typing is debounced by 150 ms, the field updates at once`() = runTest(dispatcher) {
        start()
        vm.onEvent(VaultListEvent.OpenSearch)
        vm.onEvent(VaultListEvent.QueryChanged("bank"))
        runCurrent()
        assertEquals("bank", vm.state.value.query)
        assertEquals(4, vm.state.value.rows.size)
        advanceTimeBy(VaultListViewModel.SEARCH_DEBOUNCE_MILLIS - 1)
        runCurrent()
        assertEquals(4, vm.state.value.rows.size)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(4L), ids())
    }

    @Test fun `only the last of quick keystrokes is applied`() = runTest(dispatcher) {
        start()
        vm.onEvent(VaultListEvent.OpenSearch)
        listOf("i", "in", "ins").forEach {
            vm.onEvent(VaultListEvent.QueryChanged(it))
            advanceTimeBy(50)
            runCurrent()
        }
        assertEquals(4, vm.state.value.rows.size)
        advanceTimeBy(VaultListViewModel.SEARCH_DEBOUNCE_MILLIS)
        runCurrent()
        assertEquals(listOf(1L), ids())
    }

    @Test fun `clearing the query shows every row at once`() = runTest(dispatcher) {
        start()
        search("bank")
        vm.onEvent(VaultListEvent.QueryChanged(""))
        runCurrent()
        assertEquals(listOf(4L, 3L, 2L, 1L), ids())
        assertTrue(vm.state.value.searchActive)
        assertFalse(vm.state.value.filtering)
    }

    @Test fun `whitespace-only query is no filter`() = runTest(dispatcher) {
        start()
        search("   ")
        assertEquals(4, vm.state.value.rows.size)
        assertFalse(vm.state.value.filtering)
    }

    @Test fun `close search clears the query and the filter at once`() = runTest(dispatcher) {
        start()
        search("bank")
        send(VaultListEvent.CloseSearch)
        with(vm.state.value) {
            assertFalse(searchActive)
            assertEquals("", query)
            assertFalse(filtering)
            assertEquals(4, rows.size)
        }
    }

    @Test fun `rows carry the highlight of the match`() = runTest(dispatcher) {
        start()
        search("gram")
        assertEquals(5 until 9, vm.state.value.rows.single().highlight)
        send(VaultListEvent.CloseSearch)
        vm.state.value.rows.forEach { assertNull(it.highlight) }
    }

    @Test fun `no results is not the empty vault`() = runTest(dispatcher) {
        start()
        search("zzz")
        assertTrue(vm.state.value.noResults)
        assertFalse(vm.state.value.isEmpty)
    }

    @Test fun `empty vault stays the empty state while searching`() = runTest(dispatcher) {
        listOf(1L, 2L, 3L, 4L).forEach(store::remove)
        start()
        search("g")
        assertTrue(vm.state.value.isEmpty)
        assertFalse(vm.state.value.noResults)
    }

    @Test fun `database changes are filtered too`() = runTest(dispatcher) {
        start()
        search("g")
        store.insert(ValidatedEntry("Gmail", "me", null, null, "pw"))
        store.insert(ValidatedEntry("Bank 2", "me", null, null, "pw"))
        runCurrent()
        assertEquals(listOf("Gmail", "google", "Google", "instagram"), vm.state.value.rows.map { it.service })
    }

    // ---- search vs reordering ---------------------------------------------------------------------

    @Test fun `reordering is off while a query is active in Custom mode, with a hint`() = runTest(dispatcher) {
        start(SortMode.CUSTOM)
        vm.onEvent(VaultListEvent.OpenSearch)
        runCurrent()
        assertTrue(vm.state.value.reorderable) // open but empty: normal list
        assertFalse(vm.state.value.showClearToReorder)
        search("o")
        assertFalse(vm.state.value.reorderable)
        assertTrue(vm.state.value.showClearToReorder)
        send(VaultListEvent.CloseSearch)
        assertTrue(vm.state.value.reorderable)
        assertFalse(vm.state.value.showClearToReorder)
    }

    @Test fun `no reorder hint outside Custom mode`() = runTest(dispatcher) {
        start(SortMode.ALPHA_ASC)
        search("o")
        assertFalse(vm.state.value.showClearToReorder)
    }

    @Test fun `drag and move actions are ignored while filtering`() = runTest(dispatcher) {
        start(SortMode.CUSTOM)
        search("o") // 3, 2
        send(VaultListEvent.DragStarted)
        send(VaultListEvent.Move(fromId = 3, toId = 2))
        send(VaultListEvent.DragEnded)
        send(VaultListEvent.MoveUp(2))
        send(VaultListEvent.MoveDown(3))
        assertEquals(listOf(3L, 2L), ids())
        assertTrue(store.reorders.isEmpty())
    }

    @Test fun `reordering stays off until the cleared query is applied`() = runTest(dispatcher) {
        start(SortMode.CUSTOM)
        search("o")
        vm.onEvent(VaultListEvent.QueryChanged("og")) // new filter pending in the debounce
        runCurrent()
        assertFalse(vm.state.value.reorderable)
        vm.onEvent(VaultListEvent.QueryChanged(""))
        runCurrent()
        assertTrue(vm.state.value.reorderable)
        assertEquals(listOf(1L, 3L, 4L, 2L), ids()) // full list shown before reordering is allowed
    }

    @Test fun `a drag in progress never persists a filtered subset`() = runTest(dispatcher) {
        start(SortMode.CUSTOM) // 1, 3, 4, 2
        send(VaultListEvent.DragStarted)
        send(VaultListEvent.Move(fromId = 1, toId = 3)) // 3, 1, 4, 2
        search("o") // filter applied mid-drag (not reachable from the UI, but must be safe)
        send(VaultListEvent.DragEnded)
        assertEquals(listOf(listOf(3L, 1L, 4L, 2L)), store.reorders) // the whole list, never a subset
    }

    // ---- privacy -------------------------------------------------------------------------------------

    @Test fun `lock clears the query and closes search`() = runTest(dispatcher) {
        start()
        search("bank")
        store.lockNow()
        runCurrent()
        with(vm.state.value) {
            assertFalse(searchActive)
            assertEquals("", query)
            assertFalse(filtering)
            assertFalse(loadFailed)
        }
    }

    @Test fun `state never prints the query or service names`() = runTest(dispatcher) {
        start()
        search("instagr")
        val text = vm.state.value.toString()
        assertFalse(text, text.contains("instagr"))
        assertFalse(text, text.contains("Bank"))
    }
}
