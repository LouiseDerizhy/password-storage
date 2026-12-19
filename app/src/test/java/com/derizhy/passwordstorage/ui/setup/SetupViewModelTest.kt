package com.derizhy.passwordstorage.ui.setup

import com.derizhy.passwordstorage.core.crypto.BiometricCipherResult
import com.derizhy.passwordstorage.core.security.LockState
import com.derizhy.passwordstorage.ui.FakeBiometricKeys
import com.derizhy.passwordstorage.ui.Vault
import com.derizhy.passwordstorage.ui.components.BiometricOutcome
import com.derizhy.passwordstorage.ui.digits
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import javax.crypto.Cipher

@OptIn(ExperimentalCoroutinesApi::class)
class SetupViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val pin = "24681357"
    private val vault = Vault(dispatcher.scheduler, setUp = false, correctPin = pin)
    private val bio = FakeBiometricKeys()
    private var strongBiometrics = true

    private lateinit var vm: SetupViewModel
    private val finished = mutableListOf<Unit>()
    private val requests = mutableListOf<Cipher>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.start() {
        vault.manager.initialize()
        vm = SetupViewModel(vault.manager, bio) { strongBiometrics }
        backgroundScope.launch { vm.finished.toList(finished) }
        backgroundScope.launch { vm.biometricRequests.toList(requests) }
        runCurrent()
    }

    private fun TestScope.enter(value: String) {
        value.digits().forEach { vm.onEvent(SetupEvent.Digit(it)) }
        runCurrent()
    }

    @Test fun `first PIN moves to confirm without touching the vault`() = runTest(dispatcher) {
        start()
        enter(pin)
        assertEquals(SetupStep.Confirm, vm.state.value.step)
        assertEquals(0, vm.state.value.filled)
        assertTrue(vault.keys.pinsSeen.isEmpty())
        assertEquals(LockState.NotSetUp, vault.manager.state.value)
    }

    @Test fun `mismatch shakes and restarts from enter`() = runTest(dispatcher) {
        start()
        enter(pin)
        enter("20481024")
        with(vm.state.value) {
            assertEquals(SetupStep.Enter, step)
            assertEquals(SetupMessage.Mismatch, message)
            assertEquals(1, shakeKey)
            assertEquals(0, filled)
        }
        assertTrue(vault.keys.pinsSeen.isEmpty())
        // Fresh start: the next 8 digits are a new first entry.
        enter("20481024")
        assertEquals(SetupStep.Confirm, vm.state.value.step)
        assertNull(vm.state.value.message)
    }

    @Test fun `back on confirm returns to enter and forgets the first PIN`() = runTest(dispatcher) {
        start()
        enter(pin)
        vm.onEvent(SetupEvent.Back)
        assertEquals(SetupStep.Enter, vm.state.value.step)
        enter("86420975")
        enter("86420975")
        assertEquals(LockState.Unlocked, vault.manager.state.value)
    }

    @Test fun `matching PINs create the vault, wipe the PIN and offer biometrics`() = runTest(dispatcher) {
        start()
        enter(pin)
        enter(pin)
        assertEquals(LockState.Unlocked, vault.manager.state.value)
        assertEquals(SetupStep.BiometricOffer, vm.state.value.step)
        assertEquals(1, vault.keys.pinsSeen.size)
        assertTrue(vault.keys.pinsSeen.single().all { it == '\u0000' })
        assertTrue(finished.isEmpty())
    }

    @Test fun `no strong biometrics - finishes straight after creating`() = runTest(dispatcher) {
        strongBiometrics = false
        start()
        enter(pin)
        enter(pin)
        assertEquals(1, finished.size)
        assertEquals(SetupStep.Creating, vm.state.value.step)
    }

    @Test fun `setup failure is reported and restarts`() = runTest(dispatcher) {
        vault.keys.setupFails = true
        start()
        enter(pin)
        enter(pin)
        assertEquals(SetupStep.Enter, vm.state.value.step)
        assertEquals(SetupMessage.CreateFailed, vm.state.value.message)
        assertTrue(vault.keys.pinsSeen.single().all { it == '\u0000' })
        assertTrue(finished.isEmpty())
    }

    @Test fun `skip finishes without enabling biometrics`() = runTest(dispatcher) {
        start()
        enter(pin); enter(pin)
        vm.onEvent(SetupEvent.SkipBiometric)
        runCurrent()
        assertEquals(1, finished.size)
        assertFalse(vault.keys.enabledBiometric)
    }

    @Test fun `enable - prompt success wraps the DEK and finishes`() = runTest(dispatcher) {
        start()
        enter(pin); enter(pin)
        vm.onEvent(SetupEvent.EnableBiometric)
        runCurrent()
        assertTrue(vm.state.value.biometricBusy)
        assertEquals(1, requests.size)
        vm.onBiometricOutcome(BiometricOutcome.Success(requests.single()))
        runCurrent()
        assertTrue(vault.keys.enabledBiometric)
        assertEquals(1, finished.size)
    }

    @Test fun `enable - cancel cleans up the key and stays on the offer`() = runTest(dispatcher) {
        start()
        enter(pin); enter(pin)
        vm.onEvent(SetupEvent.EnableBiometric)
        runCurrent()
        vm.onBiometricOutcome(BiometricOutcome.Cancelled)
        runCurrent()
        assertEquals(1, bio.disableCalls)
        with(vm.state.value) {
            assertEquals(SetupStep.BiometricOffer, step)
            assertFalse(biometricBusy)
            assertNull(message)
        }
        assertTrue(finished.isEmpty())
    }

    @Test fun `enable - prompt error is shown and cleaned up`() = runTest(dispatcher) {
        start()
        enter(pin); enter(pin)
        vm.onEvent(SetupEvent.EnableBiometric)
        runCurrent()
        vm.onBiometricOutcome(BiometricOutcome.Error("Sensor busy"))
        runCurrent()
        assertEquals(1, bio.disableCalls)
        assertEquals(SetupMessage.BiometricError("Sensor busy"), vm.state.value.message)
    }

    @Test fun `enable - key unavailable shows a message, no prompt`() = runTest(dispatcher) {
        bio.enrollmentCipher = BiometricCipherResult.Unavailable(IllegalStateException("no keystore"))
        start()
        enter(pin); enter(pin)
        vm.onEvent(SetupEvent.EnableBiometric)
        runCurrent()
        assertTrue(requests.isEmpty())
        assertEquals(SetupMessage.BiometricUnavailable, vm.state.value.message)
        assertFalse(vm.state.value.biometricBusy)
    }

    @Test fun `digits are ignored outside the PIN steps`() = runTest(dispatcher) {
        start()
        enter(pin); enter(pin)
        enter("1234")
        assertEquals(0, vm.state.value.filled)
        assertEquals(SetupStep.BiometricOffer, vm.state.value.step)
    }

    @Test fun `weak PINs are rejected on the first entry and never reach the vault`() = runTest(dispatcher) {
        start()
        listOf("11111111", "12345678", "87654321", "12121212", "12341234", "90123456").forEachIndexed { i, weak ->
            enter(weak)
            with(vm.state.value) {
                assertEquals(weak, SetupStep.Enter, step)
                assertEquals(SetupMessage.TooEasy, message)
                assertEquals(i + 1, shakeKey)
                assertEquals(0, filled)
            }
        }
        assertTrue(vault.keys.pinsSeen.isEmpty())
        enter(pin)
        assertEquals(SetupStep.Confirm, vm.state.value.step)
        assertNull(vm.state.value.message)
    }
}
