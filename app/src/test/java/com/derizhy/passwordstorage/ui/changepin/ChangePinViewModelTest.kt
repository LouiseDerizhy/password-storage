package com.derizhy.passwordstorage.ui.changepin

import com.derizhy.passwordstorage.core.security.LockState
import com.derizhy.passwordstorage.core.security.UnlockResult
import com.derizhy.passwordstorage.ui.Vault
import com.derizhy.passwordstorage.ui.digits
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
class ChangePinViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val current = "11223344"
    private val newPin = "73915820"
    private val vault = Vault(dispatcher.scheduler, setUp = true, correctPin = current)

    private lateinit var vm: ChangePinViewModel
    private val done = mutableListOf<Unit>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.start(unlock: Boolean = true) {
        vault.manager.initialize()
        if (unlock) assertEquals(UnlockResult.Success, vault.manager.unlockWithPin(current.toCharArray()))
        vm = ChangePinViewModel(vault.manager, vault.lockout)
        backgroundScope.launch { vm.done.toList(done) }
        runCurrent()
    }

    private fun TestScope.enter(value: String) {
        value.digits().forEach { vm.onEvent(ChangePinEvent.Digit(it)) }
        runCurrent()
    }

    private fun allPinsWiped() = vault.keys.pinsSeen.all { pin -> pin.all { it == '\u0000' } }

    @Test fun `full flow changes the PIN, wipes every copy and signals done`() = runTest(dispatcher) {
        start()
        assertEquals(ChangePinStep.Current, vm.state.value.step)
        enter(current)
        assertEquals(ChangePinStep.New, vm.state.value.step)
        enter(newPin)
        assertEquals(ChangePinStep.Confirm, vm.state.value.step)
        enter(newPin)
        assertEquals(listOf(newPin), vault.keys.changes)
        assertEquals(1, done.size)
        assertTrue(allPinsWiped())
        assertEquals(LockState.Unlocked, vault.manager.state.value)
    }

    @Test fun `wrong current PIN shakes, stays on step 1 and counts toward the lockout`() = runTest(dispatcher) {
        start()
        enter("00000000")
        with(vm.state.value) {
            assertEquals(ChangePinStep.Current, step)
            assertEquals(1, shakeKey)
            assertEquals(0, filled)
            assertEquals(ChangePinMessage.WrongPin(attemptsLeft = 4), message)
            assertTrue(inputEnabled)
        }
        assertEquals(1, vault.lockout.failedAttempts())
        assertTrue(allPinsWiped())
    }

    @Test fun `fifth wrong current PIN starts the shared lockout countdown`() = runTest(dispatcher) {
        start()
        repeat(5) { enter("00000000") }
        with(vm.state.value) {
            assertFalse(inputEnabled)
            assertEquals(ChangePinMessage.LockedOut(30), message)
        }
        enter(current) // ignored while locked out
        assertEquals(ChangePinStep.Current, vm.state.value.step)
        advanceTimeBy(30_001)
        runCurrent()
        assertTrue(vm.state.value.inputEnabled)
        enter(current)
        assertEquals(ChangePinStep.New, vm.state.value.step)
    }

    @Test fun `screen opened during a lockout shows the countdown`() = runTest(dispatcher) {
        vault.manager.initialize()
        assertEquals(UnlockResult.Success, vault.manager.unlockWithPin(current.toCharArray()))
        repeat(5) { vault.manager.verifyPin("00000000".toCharArray()) }
        vm = ChangePinViewModel(vault.manager, vault.lockout)
        runCurrent()
        assertFalse(vm.state.value.inputEnabled)
        assertTrue(vm.state.value.message is ChangePinMessage.LockedOut)
    }

    @Test fun `weak new PIN is rejected on step 2`() = runTest(dispatcher) {
        start()
        enter(current)
        listOf("12345678", "11111111", "12121212", "12341234", "78901234").forEachIndexed { i, weak ->
            enter(weak)
            with(vm.state.value) {
                assertEquals(weak, ChangePinStep.New, step)
                assertEquals(ChangePinMessage.TooEasy, message)
                assertEquals(i + 1, shakeKey)
            }
        }
        assertTrue(vault.keys.changes.isEmpty())
    }

    @Test fun `new PIN equal to the current one is rejected`() = runTest(dispatcher) {
        start()
        enter(current)
        enter(current)
        assertEquals(ChangePinStep.New, vm.state.value.step)
        assertEquals(ChangePinMessage.SameAsCurrent, vm.state.value.message)
    }

    @Test fun `confirm mismatch shakes and goes back to step 2`() = runTest(dispatcher) {
        start()
        enter(current)
        enter(newPin)
        enter("73915821")
        with(vm.state.value) {
            assertEquals(ChangePinStep.New, step)
            assertEquals(ChangePinMessage.Mismatch, message)
            assertEquals(1, shakeKey)
        }
        enter(newPin)
        enter(newPin)
        assertEquals(listOf(newPin), vault.keys.changes)
    }

    @Test fun `back on confirm returns to step 2`() = runTest(dispatcher) {
        start()
        enter(current)
        enter(newPin)
        vm.onEvent(ChangePinEvent.Back)
        assertEquals(ChangePinStep.New, vm.state.value.step)
        assertEquals(0, vm.state.value.filled)
    }

    @Test fun `save failure keeps the old PIN and restarts`() = runTest(dispatcher) {
        vault.keys.changeFails = true
        start()
        enter(current)
        enter(newPin)
        enter(newPin)
        with(vm.state.value) {
            assertEquals(ChangePinStep.Current, step)
            assertEquals(ChangePinMessage.Failed, message)
        }
        assertEquals(current, vault.keys.correctPin)
        assertTrue(done.isEmpty())
        assertTrue(allPinsWiped())
        assertEquals(0, vault.lockout.failedAttempts())
    }

    @Test fun `keystore failure is shown and disables input`() = runTest(dispatcher) {
        start()
        vault.keys.keystoreBroken = true
        enter(current)
        assertEquals(ChangePinMessage.KeystoreFailure, vm.state.value.message)
        assertFalse(vm.state.value.inputEnabled)
        assertEquals(0, vault.lockout.failedAttempts())
    }

    @Test fun `backspace removes a digit`() = runTest(dispatcher) {
        start()
        enter("123")
        vm.onEvent(ChangePinEvent.Backspace)
        assertEquals(2, vm.state.value.filled)
        assertNull(vm.state.value.message)
    }

    @Test fun `locked vault never calls the key store`() = runTest(dispatcher) {
        start(unlock = false)
        enter(current)
        assertTrue(vault.keys.pinsSeen.isEmpty())
        assertTrue(allPinsWiped())
        assertTrue(done.isEmpty())
    }
}
