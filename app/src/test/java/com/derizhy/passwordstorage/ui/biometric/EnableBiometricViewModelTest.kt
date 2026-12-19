package com.derizhy.passwordstorage.ui.biometric

import com.derizhy.passwordstorage.core.crypto.BiometricCipherResult
import com.derizhy.passwordstorage.core.security.UnlockResult
import com.derizhy.passwordstorage.ui.FakeBiometricKeys
import com.derizhy.passwordstorage.ui.Vault
import com.derizhy.passwordstorage.ui.components.BiometricOutcome
import com.derizhy.passwordstorage.ui.digits
import com.derizhy.passwordstorage.ui.newCipher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import javax.crypto.Cipher

/** Turning biometric unlock on requires the app PIN first (fix for the enable bypass of export re-auth). */
@OptIn(ExperimentalCoroutinesApi::class)
class EnableBiometricViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val pin = "11223344"
    private val vault = Vault(dispatcher.scheduler, setUp = true, correctPin = pin)
    private val bio = FakeBiometricKeys()

    private lateinit var vm: EnableBiometricViewModel
    private val prompts = mutableListOf<Cipher>()
    private val done = mutableListOf<Unit>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.start() {
        vault.manager.initialize()
        assertEquals(UnlockResult.Success, vault.manager.unlockWithPin(pin.toCharArray()))
        vm = EnableBiometricViewModel(vault.manager, vault.lockout, bio)
        backgroundScope.launch { vm.biometricRequests.collect { prompts += it } }
        backgroundScope.launch { vm.done.collect { done += it } }
        runCurrent()
    }

    private fun TestScope.enter(code: String) {
        code.digits().forEach { vm.onEvent(EnableBiometricEvent.Digit(it)) }
        runCurrent()
    }

    @Test fun `no biometric key or prompt before a correct PIN`() = runTest(dispatcher) {
        start()
        enter(pin.dropLast(1))
        assertEquals(0, bio.enrollmentCipherCalls)
        assertTrue(prompts.isEmpty())

        enter("1") // completes a wrong PIN
        assertEquals(0, bio.enrollmentCipherCalls)
        assertTrue(prompts.isEmpty())
        assertFalse(vault.keys.enabledBiometric)
    }

    @Test fun `correct PIN then prompt success turns biometric unlock on`() = runTest(dispatcher) {
        start()
        enter(pin)
        assertEquals(EnableBiometricStep.Enrolling, vm.state.value.step)
        assertEquals(1, prompts.size)

        vm.onBiometricOutcome(BiometricOutcome.Success(prompts.single()))
        runCurrent()
        assertTrue(vault.keys.enabledBiometric)
        assertEquals(1, done.size)
    }

    @Test fun `a prompt result without a correct PIN first is ignored`() = runTest(dispatcher) {
        start()
        vm.onBiometricOutcome(BiometricOutcome.Success(newCipher()))
        runCurrent()
        assertFalse(vault.keys.enabledBiometric)
        assertTrue(done.isEmpty())
        assertEquals(0, bio.disableCalls)
    }

    @Test fun `the PIN authorizes one prompt only - a second result is ignored`() = runTest(dispatcher) {
        start()
        enter(pin)
        vm.onBiometricOutcome(BiometricOutcome.Cancelled)
        runCurrent()
        vm.onBiometricOutcome(BiometricOutcome.Success(prompts.single()))
        runCurrent()
        assertFalse(vault.keys.enabledBiometric)
        assertTrue(done.isEmpty())
    }

    @Test fun `wrong PIN counts toward the shared lockout`() = runTest(dispatcher) {
        start()
        enter("99999999")
        assertEquals(1, vault.lockout.failedAttempts())
        val message = vm.state.value.message
        assertTrue(message is EnableBiometricMessage.WrongPin)
        assertEquals(EnableBiometricStep.Pin, vm.state.value.step)
        assertTrue(vm.state.value.inputEnabled)
    }

    @Test fun `fifth wrong PIN locks out with a countdown, then input comes back`() = runTest(dispatcher) {
        start()
        repeat(5) { enter("99999999") }
        assertFalse(vm.state.value.inputEnabled)
        assertTrue(vm.state.value.message is EnableBiometricMessage.LockedOut)

        // Digits are ignored during the lockout: no attempt is counted.
        enter(pin)
        assertEquals(5, vault.lockout.failedAttempts())
        assertTrue(prompts.isEmpty())

        advanceTimeBy(31_000)
        runCurrent()
        assertTrue(vm.state.value.inputEnabled)
        enter(pin)
        assertEquals(1, prompts.size)
        assertEquals(0, vault.lockout.failedAttempts())
    }

    @Test fun `cancelled prompt cleans up the half-created key and asks for the PIN again`() = runTest(dispatcher) {
        start()
        enter(pin)
        vm.onBiometricOutcome(BiometricOutcome.Cancelled)
        runCurrent()
        assertEquals(1, bio.disableCalls)
        assertEquals(EnableBiometricStep.Pin, vm.state.value.step)
        assertNull(vm.state.value.message)
        assertTrue(vm.state.value.inputEnabled)
        assertFalse(vault.keys.enabledBiometric)
    }

    @Test fun `prompt error is reported and cleaned up`() = runTest(dispatcher) {
        start()
        enter(pin)
        vm.onBiometricOutcome(BiometricOutcome.Error("Sensor busy"))
        runCurrent()
        assertEquals(1, bio.disableCalls)
        assertEquals(EnableBiometricMessage.BiometricError("Sensor busy"), vm.state.value.message)
        assertEquals(EnableBiometricStep.Pin, vm.state.value.step)
    }

    @Test fun `biometric key unavailable is reported without a prompt`() = runTest(dispatcher) {
        bio.enrollmentCipher = BiometricCipherResult.Unavailable(IllegalStateException("no lock screen"))
        start()
        enter(pin)
        assertTrue(prompts.isEmpty())
        assertEquals(EnableBiometricMessage.Unavailable, vm.state.value.message)
        assertEquals(EnableBiometricStep.Pin, vm.state.value.step)
    }

    @Test fun `every PIN array handed to the key store is wiped`() = runTest(dispatcher) {
        start()
        enter("99999999")
        enter(pin)
        assertTrue(vault.keys.pinsSeen.isNotEmpty())
        assertTrue(vault.keys.pinsSeen.all { arr -> arr.all { it == '\u0000' } })
    }
}
