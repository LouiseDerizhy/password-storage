package com.derizhy.passwordstorage.ui.export

import com.derizhy.passwordstorage.core.backup.BackupCrypto
import com.derizhy.passwordstorage.core.backup.DecryptResult
import com.derizhy.passwordstorage.core.backup.ExportHandoff
import com.derizhy.passwordstorage.core.backup.ExportOutcome
import com.derizhy.passwordstorage.core.backup.PassphraseGenerator
import com.derizhy.passwordstorage.core.backup.ReadResult
import com.derizhy.passwordstorage.core.backup.TestKdf
import com.derizhy.passwordstorage.core.crypto.Argon2Params
import com.derizhy.passwordstorage.core.crypto.BiometricCipherResult
import com.derizhy.passwordstorage.core.security.UnlockResult
import com.derizhy.passwordstorage.data.repo.EntryStore
import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.SortMode
import com.derizhy.passwordstorage.ui.FakeBiometricKeys
import com.derizhy.passwordstorage.ui.FakeClipboard
import com.derizhy.passwordstorage.ui.FakeEntryStore
import com.derizhy.passwordstorage.ui.Vault
import com.derizhy.passwordstorage.ui.components.BiometricOutcome
import com.derizhy.passwordstorage.ui.digits
import com.derizhy.passwordstorage.ui.entry
import com.derizhy.passwordstorage.ui.memorySortModeStore
import com.derizhy.passwordstorage.ui.newCipher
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneOffset
import javax.crypto.Cipher

@OptIn(ExperimentalCoroutinesApi::class)
class ExportViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val pin = "11223344"
    private val vault = Vault(dispatcher.scheduler, setUp = true, correctPin = pin)
    private val bio = FakeBiometricKeys()
    private val store = FakeEntryStore(
        listOf(entry(1, "Google", username = "me", password = "pw1"), entry(2, "Bank", email = "a@b.co", password = "pw2").copy(sortOrder = 1)),
    )
    private val sortModes = memorySortModeStore()
    private val kdf = TestKdf()
    private val crypto = BackupCrypto(kdf, exportParams = listOf(Argon2Params(8_192, 1, 1)), clock = { 0 })
    private val handoff = ExportHandoff()
    private val clipboard = FakeClipboard()
    private val passphrase = "a long enough passphrase"

    // 2026-12-14 09:30 UTC
    private val now = 1_797_240_600_000L

    private lateinit var vm: ExportViewModel
    private val prompts = mutableListOf<Cipher>()
    private val done = mutableListOf<Unit>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private suspend fun TestScope.start(biometric: Boolean = false) {
        bio.enabled = biometric
        bio.unlockCipher = if (biometric) BiometricCipherResult.Ready(newCipher()) else BiometricCipherResult.NotEnabled
        sortModes.setMode(SortMode.CUSTOM)
        vault.manager.initialize()
        assertEquals(UnlockResult.Success, vault.manager.unlockWithPin(pin.toCharArray()))
        vm = ExportViewModel(
            lockState = vault.manager,
            lockout = vault.lockout,
            biometricKeys = bio,
            entries = store,
            sortModes = sortModes,
            crypto = crypto,
            generator = PassphraseGenerator(),
            handoff = handoff,
            clipboard = clipboard,
            clock = { now },
            zone = ZoneOffset.UTC,
            workDispatcher = dispatcher,
        )
        backgroundScope.launch { vm.biometricRequests.toList(prompts) }
        backgroundScope.launch { vm.done.toList(done) }
        runCurrent()
    }

    private fun TestScope.send(event: ExportEvent) {
        vm.onEvent(event)
        runCurrent()
    }

    private fun TestScope.enterPin(value: String) = value.digits().forEach { send(ExportEvent.Digit(it)) }

    private fun TestScope.toPassphraseStep() {
        enterPin(pin)
        send(ExportEvent.ContinueFromWarning)
    }

    private fun TestScope.fill(p: String, c: String = p) {
        send(ExportEvent.PassphraseChanged(p))
        send(ExportEvent.ConfirmChanged(c))
    }

    // ---- re-authentication (security.md §6) ------------------------------------------------------------

    @Test fun `starts with re-authentication even though the vault is unlocked`() = runTest(dispatcher) {
        start()
        assertEquals(ExportStep.ReAuth, vm.state.value.step)
        assertFalse(vm.state.value.biometricAvailable)
        assertTrue(prompts.isEmpty())
    }

    @Test fun `correct PIN moves on to the warning`() = runTest(dispatcher) {
        start()
        enterPin(pin)
        assertEquals(ExportStep.Warning, vm.state.value.step)
        assertTrue(vault.keys.pinsSeen.all { p -> p.all { it == '\u0000' } })
    }

    @Test fun `wrong PIN counts toward the shared lockout and stays`() = runTest(dispatcher) {
        start()
        enterPin("00000000")
        assertEquals(ExportStep.ReAuth, vm.state.value.step)
        assertEquals(ExportAuthMessage.WrongPin(attemptsLeft = 4), vm.state.value.authMessage)
        assertEquals(1, vm.state.value.shakeKey)
        assertEquals(1, vault.lockout.failedAttempts())
    }

    @Test fun `five wrong PINs lock the keypad with a countdown`() = runTest(dispatcher) {
        start()
        repeat(5) { enterPin("00000000") }
        assertFalse(vm.state.value.inputEnabled)
        assertEquals(ExportAuthMessage.LockedOut(30), vm.state.value.authMessage)
    }

    @Test fun `biometric enabled - prompt is offered at once with a CryptoObject cipher`() = runTest(dispatcher) {
        start(biometric = true)
        assertTrue(vm.state.value.biometricAvailable)
        assertEquals(1, prompts.size)
    }

    @Test fun `biometric success that unwraps the same DEK passes re-auth`() = runTest(dispatcher) {
        start(biometric = true)
        vm.onBiometricOutcome(BiometricOutcome.Success(prompts.single()))
        runCurrent()
        assertEquals(ExportStep.Warning, vm.state.value.step)
    }

    @Test fun `biometric that unwraps a different DEK is rejected, PIN still possible`() = runTest(dispatcher) {
        vault.keys.biometricDekByte = 9
        start(biometric = true)
        vm.onBiometricOutcome(BiometricOutcome.Success(prompts.single()))
        runCurrent()
        assertEquals(ExportStep.ReAuth, vm.state.value.step)
        assertEquals(ExportAuthMessage.BiometricFailed, vm.state.value.authMessage)
        enterPin(pin)
        assertEquals(ExportStep.Warning, vm.state.value.step)
    }

    @Test fun `cancelling the prompt leaves the PIN pad`() = runTest(dispatcher) {
        start(biometric = true)
        vm.onBiometricOutcome(BiometricOutcome.Cancelled)
        runCurrent()
        assertEquals(ExportStep.ReAuth, vm.state.value.step)
        assertNull(vm.state.value.authMessage)
        send(ExportEvent.BiometricClicked)
        assertEquals("can ask again", 2, prompts.size)
    }

    @Test fun `invalidated biometric key falls back to PIN`() = runTest(dispatcher) {
        start(biometric = true)
        bio.unlockCipher = BiometricCipherResult.Invalidated
        send(ExportEvent.BiometricClicked)
        assertFalse(vm.state.value.biometricAvailable)
        assertEquals(ExportAuthMessage.BiometricInvalidated, vm.state.value.authMessage)
    }

    @Test fun `passphrase steps are unreachable before re-auth`() = runTest(dispatcher) {
        start()
        send(ExportEvent.ContinueFromWarning)
        fill(passphrase)
        send(ExportEvent.Export)
        assertEquals(ExportStep.ReAuth, vm.state.value.step)
        assertFalse(handoff.hasPending)
    }

    // ---- passphrase rules ---------------------------------------------------------------------------------

    @Test fun `export is allowed only with 12+ characters and a matching confirmation`() = runTest(dispatcher) {
        start()
        toPassphraseStep()
        assertEquals(ExportStep.Passphrase, vm.state.value.step)
        fill("elevenchars")
        assertFalse(vm.state.value.canExport)
        assertTrue(vm.state.value.tooShort)
        fill(passphrase, passphrase + "x")
        assertFalse(vm.state.value.canExport)
        assertTrue(vm.state.value.mismatch)
        fill(passphrase)
        assertTrue(vm.state.value.canExport)
        send(ExportEvent.ConfirmChanged("a long enough passphras"))
        send(ExportEvent.Export)
        assertFalse("export ignored while invalid", handoff.hasPending)
    }

    @Test fun `generate fills both fields with a Crockford passphrase and can be copied`() = runTest(dispatcher) {
        start()
        toPassphraseStep()
        send(ExportEvent.Generate)
        val s = vm.state.value
        assertTrue(s.passphrase, Regex("^[0-9A-HJKMNP-TV-Z]{4}(-[0-9A-HJKMNP-TV-Z]{4}){4}$").matches(s.passphrase))
        assertEquals(s.passphrase, s.confirm)
        assertTrue(s.generated)
        assertTrue(s.canExport)
        send(ExportEvent.CopyGenerated)
        assertEquals(listOf(s.passphrase), clipboard.copies)
    }

    @Test fun `editing a generated passphrase drops the generated note`() = runTest(dispatcher) {
        start()
        toPassphraseStep()
        send(ExportEvent.Generate)
        send(ExportEvent.PassphraseChanged(vm.state.value.passphrase + "1"))
        assertFalse(vm.state.value.generated)
    }

    // ---- encrypt, then pick (C1 option A) -------------------------------------------------------------------

    @Test fun `export encrypts the vault, clears the fields and asks for the picker with the default name`() = runTest(dispatcher) {
        start()
        toPassphraseStep()
        fill(passphrase)
        send(ExportEvent.Export)

        assertEquals(ExportStep.Saving, vm.state.value.step)
        assertEquals("", vm.state.value.passphrase)
        assertEquals("", vm.state.value.confirm)
        assertEquals("password-storage-export-20261214-0930.json", handoff.pickRequests.tryReceive().getOrNull())
        assertTrue(handoff.hasPending)
        assertTrue("derived key wiped", kdf.keysIssued.all { it.isWiped })

        // The parked bytes are a valid export of the vault in Custom order.
        val out = ByteArrayOutputStream()
        handoff.deliver { out }
        val parsed = (crypto.read(ByteArrayInputStream(out.toByteArray())) as ReadResult.Parsed).file
        val payload = (crypto.decrypt(parsed, passphrase.toCharArray()) as DecryptResult.Success).payload
        assertEquals(SortMode.CUSTOM, payload.sortMode)
        assertEquals(listOf("Google", "Bank"), payload.entries.map { it.service })
        assertEquals(ExportOutcome.Exported(2), handoff.outcome.value)
    }

    @Test fun `an outcome while the screen is still open finishes it`() = runTest(dispatcher) {
        start()
        toPassphraseStep()
        fill(passphrase)
        send(ExportEvent.Export)
        handoff.deliver { ByteArrayOutputStream() }
        runCurrent()
        assertEquals(1, done.size)
        assertEquals("left for Settings to show", ExportOutcome.Exported(2), handoff.outcome.value)
    }

    @Test fun `not enough memory for the KDF is reported and nothing is parked`() = runTest(dispatcher) {
        start()
        val tiny = BackupCrypto(TestKdf(maxMemoryKiB = 1024), exportParams = listOf(Argon2Params(8_192, 1, 1)), clock = { 0 })
        vm = ExportViewModel(
            vault.manager, vault.lockout, bio, store, sortModes, tiny, PassphraseGenerator(), handoff, clipboard,
            clock = { now }, zone = ZoneOffset.UTC, workDispatcher = dispatcher,
        )
        runCurrent()
        toPassphraseStep()
        fill(passphrase)
        send(ExportEvent.Export)
        assertEquals(ExportStep.Passphrase, vm.state.value.step)
        assertEquals(ExportMessage.NotEnoughMemory, vm.state.value.message)
        assertFalse(handoff.hasPending)
    }

    @Test fun `a failure reading the vault is reported and nothing is parked`() = runTest(dispatcher) {
        start()
        val failing = object : EntryStore by store {
            override suspend fun snapshot(): List<Entry> = throw IllegalStateException("disk error")
        }
        vm = ExportViewModel(
            vault.manager, vault.lockout, bio, failing, sortModes, crypto, PassphraseGenerator(), handoff, clipboard,
            clock = { now }, zone = ZoneOffset.UTC, workDispatcher = dispatcher,
        )
        runCurrent()
        toPassphraseStep()
        fill(passphrase)
        send(ExportEvent.Export)
        assertEquals(ExportStep.Passphrase, vm.state.value.step)
        assertEquals(ExportMessage.Failed, vm.state.value.message)
        assertFalse(handoff.hasPending)
    }

    @Test fun `cancelled picker returns to the passphrase step`() = runTest(dispatcher) {
        start()
        toPassphraseStep()
        fill(passphrase)
        send(ExportEvent.Export)
        handoff.cancel()
        runCurrent()
        assertEquals(ExportStep.Passphrase, vm.state.value.step)
        assertNull("consumed here", handoff.outcome.value)
        assertTrue(done.isEmpty())
    }
}
