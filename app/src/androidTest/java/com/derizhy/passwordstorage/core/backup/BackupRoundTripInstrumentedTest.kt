package com.derizhy.passwordstorage.core.backup

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.derizhy.passwordstorage.core.crypto.Argon2Params
import com.derizhy.passwordstorage.core.crypto.PinKdf
import com.derizhy.passwordstorage.core.crypto.SecretBytes
import com.derizhy.passwordstorage.data.db.DbFactory
import com.derizhy.passwordstorage.data.db.VaultDatabaseHolder
import com.derizhy.passwordstorage.data.prefs.SortModeStore
import com.derizhy.passwordstorage.data.repo.EntryRepository
import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.SortMode
import com.derizhy.passwordstorage.domain.ValidatedEntry
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.UUID

/**
 * v2-features.md §5 on real Argon2id and real SQLCipher databases. Most tests use the lightest
 * params the import bounds allow, to stay fast; one test exports with the production params.
 */
@RunWith(AndroidJUnit4::class)
class BackupRoundTripInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val kdf = Argon2PassphraseKdf(PinKdf())
    private val light = listOf(Argon2Params(memoryKiB = 8_192, iterations = 1, parallelism = 1))
    private val crypto = BackupCrypto(kdf, exportParams = light, clock = { 1_765_650_000_000 })
    private val passphrase = "TRUE-HORSE-BATT-ERY0-STPL"

    private class Vault(context: android.content.Context, scope: CoroutineScope) {
        val dek = SecretBytes(ByteArray(32).also(SecureRandom()::nextBytes))
        var now = 1_000L
        val holder = VaultDatabaseHolder(opener = { DbFactory.open(context, it, name = null) })
        val repo = EntryRepository(holder, clock = { now })
        private val file = File(context.filesDir, "backup-test-${UUID.randomUUID()}.preferences_pb")
        val sortModes = SortModeStore(PreferenceDataStoreFactory.create(scope = scope) { file })
        val executor = ImportExecutor(repo, sortModes)

        suspend fun open() = holder.open(dek)
        suspend fun close() {
            holder.close()
            dek.wipe()
            file.delete()
        }

        suspend fun add(
            service: String,
            username: String? = "u",
            email: String? = null,
            phone: String? = null,
            password: String? = "pw",
            pin: String? = null,
            at: Long,
        ) {
            now = at
            repo.insert(ValidatedEntry(service, username, email, phone, password, pin))
        }

        suspend fun custom(): List<Entry> = repo.observeEntries(SortMode.CUSTOM).first()

        fun rawDb() = holder.database.value!!.openHelper.writableDatabase
    }

    private lateinit var source: Vault
    private lateinit var target: Vault

    @Before fun setUp() = runBlocking {
        source = Vault(context, scope).also { it.open() }
        target = Vault(context, scope).also { it.open() }
    }

    @After fun tearDown() = runBlocking {
        source.close()
        target.close()
        scope.cancel()
    }

    private suspend fun seedSource() {
        source.add("Google", username = "me", password = "  spaced pw  ", at = 10)
        source.add("bank", username = null, email = "a@b.co", password = "p2", at = 20)
        source.add("Shop", username = null, phone = "+6281234567", password = "p3", at = 30)
        source.add("Google", username = "work", password = "p4", at = 40)
        val ids = source.custom().map { it.id }
        source.repo.reorder(listOf(ids[2], ids[0], ids[3], ids[1])) // a non-alphabetical Custom order
        source.sortModes.setMode(SortMode.CUSTOM)
    }

    private suspend fun exportSource(): ByteArray {
        val payload = ExportPayloads.build(source.repo.snapshot(), source.sortModes.mode.first())
        return ByteArrayOutputStream().also { crypto.export(payload, passphrase.toCharArray(), it) }.toByteArray()
    }

    private fun decrypt(bytes: ByteArray, pass: String = passphrase): DecryptResult {
        val parsed = (crypto.read(ByteArrayInputStream(bytes)) as ReadResult.Parsed).file
        return crypto.decrypt(parsed, pass.toCharArray())
    }

    private fun Entry.content() = listOf(service, username, email, phone, password, pin, createdAt, updatedAt)

    // ---- §5: round trip --------------------------------------------------------------------------------

    @Test fun exportThenReplaceOnAFreshVaultGivesIdenticalEntriesAndOrder() = runBlocking {
        seedSource()
        target.sortModes.setMode(SortMode.ALPHA_ASC)
        val payload = (decrypt(exportSource()) as DecryptResult.Success).payload
        val plan = ImportPlanner.plan(payload, target.repo.snapshot(), ImportMode.REPLACE, ExportFormat.VERSION)
        assertEquals(4, target.executor.execute(plan))

        assertEquals(source.custom().map { it.content() }, target.custom().map { it.content() })
        assertEquals(listOf(0, 1, 2, 3), target.custom().map { it.sortOrder })
        assertEquals(SortMode.CUSTOM, target.sortModes.mode.first())
    }

    @Test fun productionParamsRoundTrip() = runBlocking {
        seedSource()
        val real = BackupCrypto(kdf, clock = { 0 })
        val payload = ExportPayloads.build(source.repo.snapshot(), SortMode.CUSTOM)
        val bytes = ByteArrayOutputStream().also { real.export(payload, passphrase.toCharArray(), it) }.toByteArray()
        val parsed = (real.read(ByteArrayInputStream(bytes)) as ReadResult.Parsed).file
        assertTrue(
            "${parsed.header.kdf}",
            (parsed.header.kdf.memoryKiB == 131_072 && parsed.header.kdf.iterations == 4) ||
                (parsed.header.kdf.memoryKiB == 65_536 && parsed.header.kdf.iterations == 6),
        )
        val r = real.decrypt(parsed, passphrase.toCharArray())
        assertEquals(payload, (r as DecryptResult.Success).payload)
    }

    // ---- v3 §3: format version 2 with PINs, real Argon2 ---------------------------------------------

    @Test fun pinOnlyAndBothRoundTripThroughFormatVersion2() = runBlocking {
        source.add("Card", username = "card", password = null, pin = "0042", at = 10)
        source.add("Bank", username = "me", password = " pw ", pin = "123456789012", at = 20)
        source.add("Mail", username = "me", password = "only-pw", at = 30)
        val bytes = exportSource()
        assertEquals(2, (crypto.read(ByteArrayInputStream(bytes)) as ReadResult.Parsed).file.header.version)

        val r = decrypt(bytes) as DecryptResult.Success
        assertEquals(2, r.version)
        val plan = ImportPlanner.plan(r.payload, target.repo.snapshot(), ImportMode.REPLACE, r.version)
        assertEquals(3, target.executor.execute(plan))
        assertEquals(source.custom().map { it.content() }, target.custom().map { it.content() })
        assertEquals(listOf("0042", "123456789012", null), target.custom().map { it.pin })
        assertEquals(listOf(null, " pw ", "only-pw"), target.custom().map { it.password })
    }

    // ---- §5: wrong passphrase, tampering on real Argon2 -------------------------------------------------

    @Test fun wrongPassphraseFailsAndTheVaultIsUntouched() = runBlocking {
        seedSource()
        target.add("Existing", at = 1)
        val before = target.custom().map { it.content() }
        assertEquals(DecryptResult.Failed(BackupError.WrongPassphraseOrDamaged), decrypt(exportSource(), "TRUE-HORSE-BATT-ERY0-STPM"))
        assertEquals(before, target.custom().map { it.content() })
    }

    @Test fun flippedCiphertextByteFails() = runBlocking {
        seedSource()
        val bytes = exportSource()
        val text = bytes.decodeToString()
        val key = "\"ciphertext\":\""
        val at = text.indexOf(key) + key.length + 10
        val swapped = if (text[at] == 'A') 'B' else 'A'
        val tampered = (text.substring(0, at) + swapped + text.substring(at + 1)).encodeToByteArray()
        assertEquals(DecryptResult.Failed(BackupError.WrongPassphraseOrDamaged), decrypt(tampered))
    }

    @Test fun changedHeaderFieldFails() = runBlocking {
        seedSource()
        val tampered = exportSource().decodeToString().replace("\"iterations\":1", "\"iterations\":2").encodeToByteArray()
        assertEquals(DecryptResult.Failed(BackupError.WrongPassphraseOrDamaged), decrypt(tampered))
    }

    // ---- §5: merge with duplicates -----------------------------------------------------------------------

    @Test fun mergeSkipsDuplicatesAndAppendsAfterTheCurrentEntries() = runBlocking {
        seedSource()
        target.add("Mine", at = 1)
        target.add("GOOGLE", username = "me", password = "  spaced pw  ", at = 2) // duplicate of a source entry
        target.sortModes.setMode(SortMode.ALPHA_DESC)
        val payload = (decrypt(exportSource()) as DecryptResult.Success).payload
        val plan = ImportPlanner.plan(payload, target.repo.snapshot(), ImportMode.MERGE, ExportFormat.VERSION)
        assertEquals(4, plan.found)
        assertEquals(1, plan.duplicates)
        assertEquals(0, plan.invalid)
        assertEquals(3, target.executor.execute(plan))

        val after = target.custom()
        assertEquals(5, after.size)
        assertEquals(listOf("Mine", "GOOGLE"), after.take(2).map { it.service })
        // Appended in the file's order: Shop, Google(work), bank (Google/me was the duplicate).
        assertEquals(listOf("Shop", "Google", "bank"), after.drop(2).map { it.service })
        assertEquals(after.map { it.sortOrder }.sorted(), after.map { it.sortOrder })
        assertEquals("merge keeps the current sort mode", SortMode.ALPHA_DESC, target.sortModes.mode.first())
    }

    // ---- §5: failure mid-import rolls back ---------------------------------------------------------------

    @Test fun failureInTheMiddleOfAReplaceLeavesTheVaultUnchanged() = runBlocking {
        seedSource()
        target.add("Keep1", at = 1)
        target.add("Keep2", at = 2)
        target.sortModes.setMode(SortMode.ALPHA_ASC)
        val before = target.custom().map { it.content() }
        // Abort inside the transaction on the 3rd imported row (after the delete and 2 inserts).
        target.rawDb().execSQL(
            "CREATE TRIGGER fail_mid_import BEFORE INSERT ON entries WHEN NEW.service = 'Google' AND NEW.username = 'work' " +
                "BEGIN SELECT RAISE(ABORT, 'simulated failure'); END",
        )
        val payload = (decrypt(exportSource()) as DecryptResult.Success).payload
        val plan = ImportPlanner.plan(payload, target.repo.snapshot(), ImportMode.REPLACE, ExportFormat.VERSION)
        try {
            target.executor.execute(plan)
            fail("the simulated failure must propagate")
        } catch (expected: Exception) {
        }
        assertEquals(before, target.custom().map { it.content() })
        assertEquals("sort mode is applied only after a successful import", SortMode.ALPHA_ASC, target.sortModes.mode.first())
    }

    @Test fun failureInTheMiddleOfAMergeLeavesTheVaultUnchanged() = runBlocking {
        seedSource()
        target.add("Keep", at = 1)
        val before = target.custom().map { it.content() }
        target.rawDb().execSQL(
            "CREATE TRIGGER fail_mid_import BEFORE INSERT ON entries WHEN NEW.service = 'bank' " +
                "BEGIN SELECT RAISE(ABORT, 'simulated failure'); END",
        )
        val payload = (decrypt(exportSource()) as DecryptResult.Success).payload
        try {
            target.executor.execute(ImportPlanner.plan(payload, target.repo.snapshot(), ImportMode.MERGE, ExportFormat.VERSION))
            fail("the simulated failure must propagate")
        } catch (expected: Exception) {
        }
        assertEquals(before, target.custom().map { it.content() })
    }

    @Test fun exportPayloadCarriesCustomOrderAsSortOrderAndNoIds() = runBlocking {
        seedSource()
        val payload = ExportPayloads.build(source.repo.snapshot(), SortMode.CUSTOM)
        assertEquals(listOf("Shop", "Google", "Google", "bank"), payload.entries.map { it.service })
        assertEquals(listOf(0, 1, 2, 3), payload.entries.map { it.sortOrder })
        val bytes = exportSource()
        val plain = (decrypt(bytes) as DecryptResult.Success).payload
        assertEquals(payload, plain)
    }

    /** The export key is Argon2id over exactly the passphrase's UTF-8 bytes (v2-features.md §3), no padding. */
    @Test fun exportKeyIsArgon2OverExactlyThePassphraseBytes() {
        val salt = ByteArray(16) { it.toByte() }
        val params = light.single()
        val text = "Čačak-šifra-€uro"
        val bytes = text.toByteArray(Charsets.UTF_8)
        val exact = java.nio.ByteBuffer.allocateDirect(bytes.size).put(bytes).also { it.flip() }
        val expected = PinKdf().deriveFromBytes(exact, salt, params)
        val actual = kdf.derive(text.toCharArray(), salt, params)
        assertTrue(expected.bytes().contentEquals(actual.bytes()))
    }
}
