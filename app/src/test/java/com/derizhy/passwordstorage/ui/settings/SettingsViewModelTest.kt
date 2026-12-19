package com.derizhy.passwordstorage.ui.settings

import com.derizhy.passwordstorage.core.security.LockState
import com.derizhy.passwordstorage.core.security.UnlockResult
import com.derizhy.passwordstorage.data.prefs.AppearanceStore
import com.derizhy.passwordstorage.domain.ThemeMode
import com.derizhy.passwordstorage.ui.FakeBiometricKeys
import com.derizhy.passwordstorage.ui.MemoryDataStore
import com.derizhy.passwordstorage.ui.Vault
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

/** Biometric toggle and Lock now moved here from the vault list (v2-features.md §0). */
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val pin = "11223344"
    private val vault = Vault(dispatcher.scheduler, setUp = true, correctPin = pin)
    private val bio = FakeBiometricKeys()
    private val appearance = AppearanceStore(MemoryDataStore())
    private var strongBiometrics = true

    private lateinit var vm: SettingsViewModel
    private val messages = mutableListOf<SettingsMessage>()
    private val enableRequests = mutableListOf<Unit>()
    private val closeRequests = mutableListOf<Unit>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.start() {
        vault.manager.initialize()
        assertEquals(UnlockResult.Success, vault.manager.unlockWithPin(pin.toCharArray()))
        vm = SettingsViewModel(vault.manager, bio, appearance) { strongBiometrics }
        backgroundScope.launch { vm.messages.toList(messages) }
        backgroundScope.launch { vm.enableRequests.toList(enableRequests) }
        backgroundScope.launch { vm.closeRequests.toList(closeRequests) }
        runCurrent()
    }

    @Test fun `lock now locks the vault, then asks to close the app once`() = runTest(dispatcher) {
        start()
        assertTrue(closeRequests.isEmpty())
        vm.onEvent(SettingsEvent.LockNow)
        assertEquals(LockState.Locked, vault.manager.state.value)
        runCurrent()
        assertEquals(1, closeRequests.size)
    }

    @Test fun `biometric item hidden without strong biometrics unless already on`() = runTest(dispatcher) {
        strongBiometrics = false
        start()
        assertFalse(vm.state.value.biometricToggleVisible)

        bio.enabled = true
        val vm2 = SettingsViewModel(vault.manager, bio, appearance) { false }
        runCurrent()
        assertTrue(vm2.state.value.biometricToggleVisible)
        assertTrue(vm2.state.value.biometricEnabled)
    }

    @Test fun `turning on never prompts here - it asks for the PIN screen`() = runTest(dispatcher) {
        start()
        vm.onEvent(SettingsEvent.ToggleBiometric)
        runCurrent()
        assertEquals(1, enableRequests.size)
        assertEquals(0, bio.enrollmentCipherCalls)
        assertFalse(vault.keys.enabledBiometric)
        assertFalse(vm.state.value.biometricEnabled)
        assertTrue(messages.isEmpty())
    }

    @Test fun `enabled by the PIN screen - state refreshed and announced once`() = runTest(dispatcher) {
        start()
        bio.enabled = true // what EnableBiometricViewModel left behind
        vm.onEvent(SettingsEvent.BiometricEnabledElsewhere)
        runCurrent()
        assertTrue(vm.state.value.biometricEnabled)
        assertEquals(listOf<SettingsMessage>(SettingsMessage.BiometricEnabled), messages)
    }

    @Test fun `enabled-elsewhere signal without an actual key announces nothing`() = runTest(dispatcher) {
        start()
        vm.onEvent(SettingsEvent.BiometricEnabledElsewhere)
        runCurrent()
        assertFalse(vm.state.value.biometricEnabled)
        assertTrue(messages.isEmpty())
    }

    @Test fun `turning off disables biometric`() = runTest(dispatcher) {
        bio.enabled = true
        start()
        vm.onEvent(SettingsEvent.ToggleBiometric)
        runCurrent()
        assertEquals(1, bio.disableCalls)
        assertFalse(vm.state.value.biometricEnabled)
        assertEquals(listOf<SettingsMessage>(SettingsMessage.BiometricDisabled), messages)
        assertTrue(enableRequests.isEmpty())
    }

    @Test fun `theme defaults to system and a choice is stored and reflected`() = runTest(dispatcher) {
        start()
        assertEquals(ThemeMode.SYSTEM, vm.state.value.themeMode)
        vm.onEvent(SettingsEvent.SetTheme(ThemeMode.DARK))
        runCurrent()
        assertEquals(ThemeMode.DARK, appearance.themeMode.first())
        assertEquals(ThemeMode.DARK, vm.state.value.themeMode)
        vm.onEvent(SettingsEvent.SetTheme(ThemeMode.LIGHT))
        runCurrent()
        assertEquals(ThemeMode.LIGHT, vm.state.value.themeMode)
    }
}
