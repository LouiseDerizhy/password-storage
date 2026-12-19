package com.derizhy.passwordstorage.ui.lock

import com.derizhy.passwordstorage.core.crypto.BiometricCipherResult
import com.derizhy.passwordstorage.core.security.LockState
import com.derizhy.passwordstorage.ui.FakeBiometricKeys
import com.derizhy.passwordstorage.ui.Vault
import com.derizhy.passwordstorage.ui.components.BiometricOutcome
import com.derizhy.passwordstorage.ui.digits
import com.derizhy.passwordstorage.ui.newCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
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
class LockViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val correct = "13572468"
    private val wrong = "00000000"
    private val vault = Vault(dispatcher.scheduler, setUp = true, correctPin = correct)
    private val bio = FakeBiometricKeys()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.newVm(): LockViewModel {
        vault.manager.initialize()
        return LockViewModel(vault.manager, vault.lockout, bio).also { runCurrent() }
    }

    private fun TestScope.enter(vm: LockViewModel, pin: String) {
        pin.digits().forEach { vm.onEvent(LockEvent.Digit(it)) }
        runCurrent()
    }

    @Test fun `digits update the count only, and the 8th submits`() = runTest(dispatcher) {
        val vm = newVm()
        "1357".digits().forEach { vm.onEvent(LockEvent.Digit(it)) }
        assertEquals(4, vm.state.value.filled)
        vm.onEvent(LockEvent.Backspace)
        assertEquals(3, vm.state.value.filled)
        vm.onEvent(LockEvent.Backspace); vm.onEvent(LockEvent.Backspace); vm.onEvent(LockEvent.Backspace)
        enter(vm, correct)
        assertEquals(LockState.Unlocked, vault.manager.state.value)
        assertEquals(0, vm.state.value.filled)
    }

    @Test fun `every PIN handed to the vault is wiped`() = runTest(dispatcher) {
        val vm = newVm()
        enter(vm, wrong)
        enter(vm, correct)
        assertEquals(2, vault.keys.pinsSeen.size)
        vault.keys.pinsSeen.forEach { pin -> assertTrue(pin.all { it == '\u0000' }) }
    }

    @Test fun `wrong PIN shakes, resets dots and counts down free attempts`() = runTest(dispatcher) {
        val vm = newVm()
        enter(vm, wrong)
        with(vm.state.value) {
            assertEquals(1, shakeKey)
            assertEquals(0, filled)
            assertTrue(inputEnabled)
            assertEquals(LockMessage.WrongPin(attemptsLeft = 4), message)
        }
        enter(vm, wrong)
        assertEquals(2, vm.state.value.shakeKey)
        assertEquals(LockMessage.WrongPin(attemptsLeft = 3), vm.state.value.message)
    }

    @Test fun `fifth failure locks the keypad and counts down to zero, then re-enables`() = runTest(dispatcher) {
        val vm = newVm()
        repeat(5) { enter(vm, wrong) }
        with(vm.state.value) {
            assertFalse(inputEnabled)
            assertEquals(LockMessage.LockedOut(30), message)
        }

        // Keypad ignores input while locked out; nothing reaches the vault.
        val before = vault.keys.pinsSeen.size
        enter(vm, correct)
        assertEquals(before, vault.keys.pinsSeen.size)
        assertEquals(0, vm.state.value.filled)

        advanceTimeBy(1_000); runCurrent()
        assertEquals(LockMessage.LockedOut(29), vm.state.value.message)
        advanceTimeBy(28_000); runCurrent()
        assertEquals(LockMessage.LockedOut(1), vm.state.value.message)
        advanceTimeBy(1_000); runCurrent()
        assertTrue(vm.state.value.inputEnabled)
        assertNull(vm.state.value.message)

        // Sixth failure doubles the lockout.
        enter(vm, wrong)
        assertEquals(LockMessage.LockedOut(60), vm.state.value.message)
    }

    @Test fun `a new screen during an active lockout starts with the countdown`() = runTest(dispatcher) {
        repeat(5) { enter(newVm(), wrong) }
        advanceTimeBy(10_000); runCurrent()
        val fresh = LockViewModel(vault.manager, vault.lockout, bio)
        runCurrent()
        assertFalse(fresh.state.value.inputEnabled)
        assertEquals(LockMessage.LockedOut(20), fresh.state.value.message)
        advanceUntilIdle()
        assertTrue(fresh.state.value.inputEnabled)
    }

    @Test fun `keystore failure disables input for good`() = runTest(dispatcher) {
        vault.keys.keystoreBroken = true
        val vm = newVm()
        enter(vm, correct)
        assertEquals(LockMessage.KeystoreFailure, vm.state.value.message)
        assertFalse(vm.state.value.inputEnabled)
        assertEquals(0, vault.lockout.failedAttempts()) // not counted
    }

    @Test fun `biometric enabled - prompts once on entry and again on button`() = runTest(dispatcher) {
        bio.enabled = true
        bio.unlockCipher = BiometricCipherResult.Ready(newCipher())
        val requests = mutableListOf<Cipher>()
        vault.manager.initialize()
        val vm = LockViewModel(vault.manager, vault.lockout, bio)
        backgroundScope.launch { vm.biometricRequests.toList(requests) }
        runCurrent()
        assertTrue(vm.state.value.biometricAvailable)
        assertEquals(1, requests.size)

        vm.onEvent(LockEvent.BiometricClicked)
        runCurrent()
        assertEquals(2, requests.size)

        vm.onBiometricOutcome(BiometricOutcome.Success(requests.last()))
        runCurrent()
        assertEquals(LockState.Unlocked, vault.manager.state.value)
    }

    @Test fun `no auto prompt while locked out`() = runTest(dispatcher) {
        repeat(5) { enter(newVm(), wrong) }
        bio.enabled = true
        bio.unlockCipher = BiometricCipherResult.Ready(newCipher())
        val calls = bio.unlockCipherCalls
        LockViewModel(vault.manager, vault.lockout, bio)
        runCurrent()
        assertEquals(calls, bio.unlockCipherCalls)
    }

    @Test fun `invalidated biometric key hides the button and explains`() = runTest(dispatcher) {
        bio.enabled = true
        bio.unlockCipher = BiometricCipherResult.Invalidated
        val vm = newVm()
        assertFalse(vm.state.value.biometricAvailable)
        assertEquals(LockMessage.BiometricInvalidated, vm.state.value.message)
    }

    @Test fun `cancelled prompt is silent, errors are shown`() = runTest(dispatcher) {
        val vm = newVm()
        vm.onBiometricOutcome(BiometricOutcome.Cancelled)
        assertNull(vm.state.value.message)
        vm.onBiometricOutcome(BiometricOutcome.Error("Too many attempts"))
        assertEquals(LockMessage.BiometricError("Too many attempts"), vm.state.value.message)
    }

    @Test fun `biometric unlock failure keeps the vault locked`() = runTest(dispatcher) {
        vault.keys.biometricUnlockFails = true
        val vm = newVm()
        vm.onBiometricOutcome(BiometricOutcome.Success(newCipher()))
        runCurrent()
        assertEquals(LockState.Locked, vault.manager.state.value)
        assertTrue(vm.state.value.message is LockMessage.BiometricError)
    }

    @Test fun `attemptsLeft matches the lockout schedule`() {
        assertEquals(4, LockViewModel.attemptsLeft(1))
        assertEquals(1, LockViewModel.attemptsLeft(4))
        assertEquals(0, LockViewModel.attemptsLeft(5))
        assertEquals(0, LockViewModel.attemptsLeft(9))
    }
}
