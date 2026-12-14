package com.nikola.passwordstorage.ui.list

import com.nikola.passwordstorage.core.security.UnlockResult
import com.nikola.passwordstorage.data.prefs.SortModeStore
import com.nikola.passwordstorage.domain.SortMode
import com.nikola.passwordstorage.ui.FakeEntryStore
import com.nikola.passwordstorage.ui.Vault
import com.nikola.passwordstorage.ui.entry
import com.nikola.passwordstorage.ui.memorySortModeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
