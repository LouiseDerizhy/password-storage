package com.nikola.passwordstorage.ui.settings

import com.nikola.passwordstorage.core.crypto.BiometricCipherResult
import com.nikola.passwordstorage.core.security.LockState
import com.nikola.passwordstorage.core.security.UnlockResult
import com.nikola.passwordstorage.ui.FakeBiometricKeys
import com.nikola.passwordstorage.ui.Vault
import com.nikola.passwordstorage.ui.components.BiometricOutcome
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

/** Biometric toggle and Lock now moved here from the vault list (v2-features.md §0). */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val pin = "11223344"
    private val vault = Vault(dispatcher.scheduler, setUp = true, correctPin = pin)
    private val bio = FakeBiometricKeys()
    private var strongBiometrics = true

    private lateinit var vm: SettingsViewModel
    private val messages = mutableListOf<SettingsMessage>()
    private val requests = mutableListOf<Cipher>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.start() {
        vault.manager.initialize()
        assertEquals(UnlockResult.Success, vault.manager.unlockWithPin(pin.toCharArray()))
        vm = SettingsViewModel(vault.manager, bio) { strongBiometrics }
        backgroundScope.launch { vm.messages.toList(messages) }
        backgroundScope.launch { vm.biometricRequests.toList(requests) }
        runCurrent()
    }

    @Test fun `lock now locks the vault`() = runTest(dispatcher) {
        start()
        vm.onEvent(SettingsEvent.LockNow)
        assertEquals(LockState.Locked, vault.manager.state.value)
    }

    @Test fun `biometric item hidden without strong biometrics unless already on`() = runTest(dispatcher) {
        strongBiometrics = false
        start()
        assertFalse(vm.state.value.biometricToggleVisible)

        bio.enabled = true
        val vm2 = SettingsViewModel(vault.manager, bio) { false }
        runCurrent()
        assertTrue(vm2.state.value.biometricToggleVisible)
        assertTrue(vm2.state.value.biometricEnabled)
    }

    @Test fun `turning on - prompt success wraps the DEK`() = runTest(dispatcher) {
        start()
        vm.onEvent(SettingsEvent.ToggleBiometric)
        runCurrent()
        assertTrue(vm.state.value.biometricBusy)
        assertEquals(1, requests.size)
        vm.onBiometricOutcome(BiometricOutcome.Success(requests.single()))
        runCurrent()
        assertTrue(vault.keys.enabledBiometric)
        assertTrue(vm.state.value.biometricEnabled)
        assertFalse(vm.state.value.biometricBusy)
        assertEquals(listOf<SettingsMessage>(SettingsMessage.BiometricEnabled), messages)
    }

    @Test fun `turning on - cancel cleans up quietly`() = runTest(dispatcher) {
        start()
        vm.onEvent(SettingsEvent.ToggleBiometric)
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
        vm.onEvent(SettingsEvent.ToggleBiometric)
        runCurrent()
        assertTrue(requests.isEmpty())
        assertEquals(listOf<SettingsMessage>(SettingsMessage.BiometricUnavailable), messages)
    }

    @Test fun `turning off disables biometric`() = runTest(dispatcher) {
        bio.enabled = true
        start()
        vm.onEvent(SettingsEvent.ToggleBiometric)
        runCurrent()
        assertEquals(1, bio.disableCalls)
        assertFalse(vm.state.value.biometricEnabled)
        assertEquals(listOf<SettingsMessage>(SettingsMessage.BiometricDisabled), messages)
        assertTrue(requests.isEmpty())
    }

    @Test fun `biometric prompt error is reported and cleaned up`() = runTest(dispatcher) {
        start()
        vm.onEvent(SettingsEvent.ToggleBiometric)
        runCurrent()
        vm.onBiometricOutcome(BiometricOutcome.Error("Sensor busy"))
        runCurrent()
        assertEquals(1, bio.disableCalls)
        assertEquals(listOf<SettingsMessage>(SettingsMessage.BiometricError("Sensor busy")), messages)
        assertFalse(vm.state.value.biometricBusy)
    }

    @Test fun `toggle is ignored while busy`() = runTest(dispatcher) {
        start()
        vm.onEvent(SettingsEvent.ToggleBiometric)
        runCurrent()
        vm.onEvent(SettingsEvent.ToggleBiometric)
        runCurrent()
        assertEquals(1, requests.size)
    }
}
