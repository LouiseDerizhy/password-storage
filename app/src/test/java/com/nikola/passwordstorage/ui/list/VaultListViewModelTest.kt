package com.nikola.passwordstorage.ui.list

import com.nikola.passwordstorage.core.security.UnlockResult
import com.nikola.passwordstorage.ui.FakeEntryStore
import com.nikola.passwordstorage.ui.Vault
import com.nikola.passwordstorage.ui.entry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
    private val store = FakeEntryStore(
        listOf(
            entry(1, "instagram", username = "insta.me"),
            entry(2, "Google", email = "a@example.com", updatedAt = 5),
            entry(3, "google", phone = "+628123456789", updatedAt = 9),
            entry(4, "Bank", username = "acct", email = "x@example.com", phone = "+6281234567"),
        ),
    )

    private lateinit var vm: VaultListViewModel

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.start() {
        vault.manager.initialize()
        assertEquals(UnlockResult.Success, vault.manager.unlockWithPin(pin.toCharArray()))
        vm = VaultListViewModel(store)
        runCurrent()
    }

    @Test fun `rows keep the repository order and pick the first filled secondary line`() = runTest(dispatcher) {
        start()
        val rows = vm.state.value.rows
        assertEquals(listOf(4L, 3L, 2L, 1L), rows.map { it.id })
        assertEquals(listOf("acct", "+628123456789", "a@example.com", "insta.me"), rows.map { it.secondary })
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
}
