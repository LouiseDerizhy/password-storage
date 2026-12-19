package com.derizhy.passwordstorage.ui.importing

import com.derizhy.passwordstorage.core.backup.BackupCrypto
import com.derizhy.passwordstorage.core.backup.ExportEntry
import com.derizhy.passwordstorage.core.backup.ExportPayload
import com.derizhy.passwordstorage.core.backup.ImportExecutor
import com.derizhy.passwordstorage.core.backup.ImportFileError
import com.derizhy.passwordstorage.core.backup.ImportHandoff
import com.derizhy.passwordstorage.core.backup.ImportMode
import com.derizhy.passwordstorage.core.backup.TestKdf
import com.derizhy.passwordstorage.core.crypto.Argon2Params
import com.derizhy.passwordstorage.domain.SortMode
import com.derizhy.passwordstorage.ui.FakeEntryStore
import com.derizhy.passwordstorage.ui.entry
import com.derizhy.passwordstorage.ui.memorySortModeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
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

@OptIn(ExperimentalCoroutinesApi::class)
class ImportViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val kdf = TestKdf()
    private val crypto = BackupCrypto(kdf, exportParams = listOf(Argon2Params(8_192, 1, 1)), clock = { 0 })
    private val handoff = ImportHandoff()
    private val store = FakeEntryStore(
        listOf(
            entry(1, "Google", username = "me", password = "pw1"),
            entry(2, "Bank", email = "a@b.co", password = "pw2").copy(sortOrder = 1),
        ),
    )
    private val sortModes = memorySortModeStore()
    private val passphrase = "a long enough passphrase"

    /** google = exact duplicate of entry 1 (service case-insensitive); "" = invalid; Zeta = new. */
    private val payload = ExportPayload(
        sortMode = SortMode.CUSTOM,
        entries = listOf(
            ExportEntry("google", "me", null, null, "pw1", 10, 11, sortOrder = 2),
            ExportEntry("Zeta", null, "z@z.co", null, "zz", 12, 13, sortOrder = 0),
            ExportEntry("", "x", null, null, "p", 0, 0, sortOrder = 1),
        ),
    )

    private lateinit var vm: ImportViewModel
    private val done = mutableListOf<Int>()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)

    @After fun tearDown() = Dispatchers.resetMain()

    private fun fileBytes(p: ExportPayload = payload): ByteArray =
        ByteArrayOutputStream().also { crypto.export(p, passphrase.toCharArray(), it) }.toByteArray()

    private fun pick(bytes: ByteArray) = handoff.deliver(crypto) { ByteArrayInputStream(bytes) }

    private fun TestScope.start(bytes: ByteArray? = fileBytes()) {
        bytes?.let(::pick)
        vm = ImportViewModel(handoff, crypto, store, ImportExecutor(store, sortModes), workDispatcher = dispatcher)
        backgroundScope.launch { vm.done.collect { done += it } }
        runCurrent()
    }

    private fun TestScope.open(pass: String = passphrase) {
        vm.onEvent(ImportEvent.PassphraseChanged(pass))
        vm.onEvent(ImportEvent.Open)
        runCurrent()
    }

    @Test
    fun `takes the picked file and asks for the passphrase`() = runTest(dispatcher) {
        start()
        assertEquals(ImportStep.Passphrase, vm.state.value.step)
        assertNull(handoff.pending.value)
        assertFalse(vm.state.value.canOpen)
    }

    @Test
    fun `rejected file shows its error and can choose another`() = runTest(dispatcher) {
        start(fileBytes().decodeToString().replace("\"version\":2,", "\"version\":3,").encodeToByteArray())
        assertEquals(ImportStep.ChooseFile, vm.state.value.step)
        assertEquals(ImportFileError.NewerVersion, vm.state.value.fileError)

        vm.onEvent(ImportEvent.ChooseFile)
        assertTrue(handoff.pickRequests.tryReceive().isSuccess)

        // The picker returned before the app locked: the screen takes the new file directly.
        pick(fileBytes())
        runCurrent()
        assertEquals(ImportStep.Passphrase, vm.state.value.step)
        assertNull(vm.state.value.fileError)
    }

    @Test
    fun `no file yet shows the chooser without an error`() = runTest(dispatcher) {
        start(bytes = null)
        assertEquals(ImportStep.ChooseFile, vm.state.value.step)
        assertNull(vm.state.value.fileError)
    }

    @Test
    fun `wrong passphrase shows one message, clears the field and touches nothing`() = runTest(dispatcher) {
        start()
        val before = store.all
        open("not the right passphrase")
        val s = vm.state.value
        assertEquals(ImportStep.Passphrase, s.step)
        assertEquals(ImportMessage.WrongPassphraseOrDamaged, s.message)
        assertEquals("", s.passphrase)
        assertEquals(before, store.all)
        assertEquals(SortMode.ALPHA_ASC, sortModes.mode.first())

        // Retry with the right one works (no lockout for a file).
        open()
        assertEquals(ImportStep.Preview, vm.state.value.step)
    }

    @Test
    fun `preview counts found, duplicates and invalid`() = runTest(dispatcher) {
        start()
        open()
        val s = vm.state.value
        assertEquals(ImportStep.Preview, s.step)
        assertEquals(ImportCounts(found = 3, duplicates = 1, invalid = 1, current = 2, mergeCount = 1, replaceCount = 2), s.counts)
        assertEquals(ImportMode.MERGE, s.mode)
        assertTrue(s.canImport)
    }

    @Test
    fun `merge appends new entries after the current last position and keeps the sort mode`() = runTest(dispatcher) {
        start()
        open()
        vm.onEvent(ImportEvent.Import)
        runCurrent()

        assertEquals(listOf(1), done)
        val zeta = store.all.single { it.service == "Zeta" }
        assertEquals(2, zeta.sortOrder)
        assertEquals(12L, zeta.createdAt)
        assertEquals(listOf("Google", "Bank", "Zeta"), store.all.map { it.service })
        assertEquals(SortMode.ALPHA_ASC, sortModes.mode.first())
    }

    @Test
    fun `replace needs the second confirmation, then uses the file's order and sort mode`() = runTest(dispatcher) {
        start()
        open()
        vm.onEvent(ImportEvent.ModeSelected(ImportMode.REPLACE))
        vm.onEvent(ImportEvent.Import)
        runCurrent()
        assertTrue(vm.state.value.confirmingReplace)
        assertEquals(2, vm.state.value.importCount)
        assertTrue(done.isEmpty())
        assertEquals(listOf("Google", "Bank"), store.all.map { it.service })

        vm.onEvent(ImportEvent.ConfirmReplace)
        runCurrent()

        assertEquals(listOf(2), done)
        val custom = store.snapshot()
        assertEquals(listOf("Zeta", "google"), custom.map { it.service })
        assertEquals(listOf(0, 1), custom.map { it.sortOrder })
        assertEquals(SortMode.CUSTOM, sortModes.mode.first())
    }

    @Test
    fun `dismissing the replace dialog writes nothing`() = runTest(dispatcher) {
        start()
        open()
        vm.onEvent(ImportEvent.ModeSelected(ImportMode.REPLACE))
        vm.onEvent(ImportEvent.Import)
        vm.onEvent(ImportEvent.DismissReplace)
        runCurrent()
        assertFalse(vm.state.value.confirmingReplace)
        assertEquals(ImportStep.Preview, vm.state.value.step)
        assertTrue(done.isEmpty())
        assertEquals(2, store.all.size)
        // A stray confirm after dismissing does nothing.
        vm.onEvent(ImportEvent.ConfirmReplace)
        runCurrent()
        assertTrue(done.isEmpty())
    }

    @Test
    fun `failed transaction reports the error and leaves the vault and sort mode unchanged`() = runTest(dispatcher) {
        start()
        open()
        store.failWrites = true
        val before = store.all
        vm.onEvent(ImportEvent.ModeSelected(ImportMode.REPLACE))
        vm.onEvent(ImportEvent.Import)
        vm.onEvent(ImportEvent.ConfirmReplace)
        runCurrent()

        assertEquals(ImportStep.Preview, vm.state.value.step)
        assertEquals(ImportMessage.ImportFailed, vm.state.value.message)
        assertTrue(done.isEmpty())
        assertEquals(before, store.all)
        assertEquals(SortMode.ALPHA_ASC, sortModes.mode.first())
    }

    @Test
    fun `nothing to import disables the import button`() = runTest(dispatcher) {
        // Only a duplicate of entry 1: Merge would write nothing.
        start(fileBytes(ExportPayload(SortMode.CUSTOM, listOf(payload.entries[0]))))
        open()
        assertEquals(0, vm.state.value.importCount)
        assertFalse(vm.state.value.canImport)
        vm.onEvent(ImportEvent.Import)
        runCurrent()
        assertTrue(done.isEmpty())
        assertEquals(2, store.all.size)
    }

    @Test
    fun `replace with no valid entries is never allowed`() = runTest(dispatcher) {
        start(fileBytes(ExportPayload(SortMode.CUSTOM, listOf(payload.entries[2]))))
        open()
        vm.onEvent(ImportEvent.ModeSelected(ImportMode.REPLACE))
        assertFalse(vm.state.value.canImport)
        vm.onEvent(ImportEvent.Import)
        assertFalse(vm.state.value.confirmingReplace)
    }

    @Test
    fun `state toString does not leak the passphrase`() = runTest(dispatcher) {
        start()
        vm.onEvent(ImportEvent.PassphraseChanged(passphrase))
        assertFalse(vm.state.value.toString().contains(passphrase))
    }
}
