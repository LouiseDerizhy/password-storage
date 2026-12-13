package com.nikola.passwordstorage.ui.list

import com.nikola.passwordstorage.core.crypto.BiometricCipherResult
import com.nikola.passwordstorage.core.security.LockState
import com.nikola.passwordstorage.core.security.UnlockResult
import com.nikola.passwordstorage.ui.FakeBiometricKeys
import com.nikola.passwordstorage.ui.FakeEntryStore
import com.nikola.passwordstorage.ui.Vault
import com.nikola.passwordstorage.ui.components.BiometricOutcome
import com.nikola.passwordstorage.ui.entry
import com.nikola.passwordstorage.ui.newCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import javax.crypto.Cipher

@OptIn(ExperimentalCoroutinesApi::class)
class VaultListViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val pin = "11223344"
    private val vault = Vault(dispatcher.scheduler, setUp = true, correctPin = pin)
    private val bio = FakeBiometricKeys()
    private var strongBiometrics = true
    private val store = FakeEntryStore(
        listOf(
            entry(1, "instagram", username = "insta.me"),
            entry(2, "Google", email = "a@example.com", updatedAt = 5),
            entry(3, "google", phone = "+628123456789", updatedAt = 9),
            entry(4, "Bank", username = "acct", email = "x@example.com", phone = "+6281234567"),
        ),
    )

    private lateinit var vm: VaultListViewModel
    private val messages = mutableListOf<VaultListMessage>()
    private val requests = mutableListOf<Cipher>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.start() {
        vault.manager.initialize()
        assertEquals(UnlockResult.Success, vault.manager.unlockWithPin(pin.toCharArray()))
        vm = VaultListViewModel(store, vault.manager, bio) { strongBiometrics }
        backgroundScope.launch { vm.messages.toList(messages) }
        backgroundScope.launch { vm.biometricRequests.toList(requests) }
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

    @Test fun `lock now locks the vault`() = runTest(dispatcher) {
        start()
        vm.onEvent(VaultListEvent.LockNow)
        assertEquals(LockState.Locked, vault.manager.state.value)
    }

    @Test fun `biometric item hidden without strong biometrics unless already on`() = runTest(dispatcher) {
        strongBiometrics = false
        start()
        assertFalse(vm.state.value.biometricToggleVisible)

        bio.enabled = true
        val vm2 = VaultListViewModel(store, vault.manager, bio) { false }
        runCurrent()
        assertTrue(vm2.state.value.biometricToggleVisible)
        assertTrue(vm2.state.value.biometricEnabled)
    }

    @Test fun `turning on - prompt success wraps the DEK`() = runTest(dispatcher) {
        start()
        vm.onEvent(VaultListEvent.ToggleBiometric)
        runCurrent()
        assertTrue(vm.state.value.biometricBusy)
        assertEquals(1, requests.size)
        vm.onBiometricOutcome(BiometricOutcome.Success(requests.single()))
        runCurrent()
        assertTrue(vault.keys.enabledBiometric)
        assertTrue(vm.state.value.biometricEnabled)
        assertFalse(vm.state.value.biometricBusy)
        assertEquals(listOf<VaultListMessage>(VaultListMessage.BiometricEnabled), messages)
    }

    @Test fun `turning on - cancel cleans up quietly`() = runTest(dispatcher) {
        start()
        vm.onEvent(VaultListEvent.ToggleBiometric)
        runCurrent()
        vm.onBiometricOutcome(BiometricOutcome.Cancelled)
        runCurrent()
        assertEquals(1, bio.disableCalls)
        assertFalse(vm.state.value.biometricEnabled)
        assertFalse(vm.state.value.biometricBusy)
        assertTrue(messages.isEmpty())
    }

    @Test fun `turning on - key unavailable reports it`() = runTest(dispatcher) {
        bio.enrollmentCipher = BiometricCipherResult.Unavailable(IllegalStateException("x"))
        start()
        vm.onEvent(VaultListEvent.ToggleBiometric)
        runCurrent()
        assertTrue(requests.isEmpty())
        assertEquals(listOf<VaultListMessage>(VaultListMessage.BiometricUnavailable), messages)
    }

    @Test fun `turning off disables biometric`() = runTest(dispatcher) {
        bio.enabled = true
        start()
        vm.onEvent(VaultListEvent.ToggleBiometric)
        runCurrent()
        assertEquals(1, bio.disableCalls)
        assertFalse(vm.state.value.biometricEnabled)
        assertEquals(listOf<VaultListMessage>(VaultListMessage.BiometricDisabled), messages)
        assertTrue(requests.isEmpty())
    }
}
