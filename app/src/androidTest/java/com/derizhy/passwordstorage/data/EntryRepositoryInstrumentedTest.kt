package com.derizhy.passwordstorage.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.derizhy.passwordstorage.core.crypto.SecretBytes
import com.derizhy.passwordstorage.data.db.DbFactory
import com.derizhy.passwordstorage.data.db.VaultDatabaseHolder
import com.derizhy.passwordstorage.data.repo.EntryRepository
import com.derizhy.passwordstorage.data.repo.VaultLockedException
import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.EntryDraft
import com.derizhy.passwordstorage.domain.EntryValidator
import com.derizhy.passwordstorage.domain.SortMode
import com.derizhy.passwordstorage.domain.ValidatedEntry
import com.derizhy.passwordstorage.domain.ValidationResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.security.SecureRandom

/** Repository against an in-memory SQLCipher database keyed by a random DEK. */
@RunWith(AndroidJUnit4::class)
class EntryRepositoryInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dek = SecretBytes(ByteArray(32).also(SecureRandom()::nextBytes))
    private var now = 1_000L
    private val holder = VaultDatabaseHolder(opener = { DbFactory.open(context, it, name = null) })
    private val repo = EntryRepository(holder, clock = { now })

    @Before fun open() = runBlocking { holder.open(dek) }

    @After fun tearDown() = runBlocking {
        holder.close()
        dek.wipe()
    }

    private fun entry(
        service: String,
        username: String? = "user",
        email: String? = null,
        phone: String? = null,
        password: String = "pw",
    ) = ValidatedEntry(service, username, email, phone, password)

    private suspend fun insertAt(time: Long, e: ValidatedEntry): Long {
        now = time
        return repo.insert(e)
    }

    private suspend fun list(mode: SortMode = SortMode.ALPHA_ASC): List<Entry> = repo.observeEntries(mode).first()

    private inline fun assertLocked(block: () -> Unit) {
        try {
            block()
            fail("expected VaultLockedException")
        } catch (expected: VaultLockedException) {
        }
    }

    // ---- CRUD -------------------------------------------------------------------------------------

    @Test fun insertAndGetByIdRoundTripsExactly() = runBlocking {
        val id = insertAt(5_000, entry("Google", "nikola", "a@b.co", "+6281234567", "  pass word  "))
        val e = repo.getById(id)!!
        assertEquals(id, e.id)
        assertEquals("Google", e.service)
        assertEquals("nikola", e.username)
        assertEquals("a@b.co", e.email)
        assertEquals("+6281234567", e.phone)
        assertEquals("  pass word  ", e.password) // never trimmed
        assertEquals(5_000, e.createdAt)
        assertEquals(5_000, e.updatedAt)
    }

    // ---- password and/or PIN (v3-features.md §1) ----------------------------------------------

    @Test fun pinOnlyEntryRoundTripsWithNullPassword() = runBlocking {
        val id = repo.insert(ValidatedEntry("Bank card", "card", null, null, password = null, pin = "0042"))
        val e = repo.getById(id)!!
        assertNull(e.password)
        assertEquals("0042", e.pin) // leading zeros kept
    }

    @Test fun passwordAndPinBothRoundTrip() = runBlocking {
        val id = repo.insert(ValidatedEntry("Bank", "me", null, null, password = " pw ", pin = "123456789012"))
        val e = repo.getById(id)!!
        assertEquals(" pw ", e.password)
        assertEquals("123456789012", e.pin)
    }

    @Test fun updateCanSwitchBetweenPasswordAndPin() = runBlocking {
        val id = repo.insert(entry("Bank"))
        assertTrue(repo.update(id, ValidatedEntry("Bank", "user", null, null, password = null, pin = "9876")))
        repo.getById(id)!!.let {
            assertNull(it.password)
            assertEquals("9876", it.pin)
        }
        assertTrue(repo.update(id, ValidatedEntry("Bank", "user", null, null, password = "back", pin = null)))
        repo.getById(id)!!.let {
            assertEquals("back", it.password)
            assertNull(it.pin)
        }
    }

    @Test fun emptyPasswordAndPinAreStoredAsNullNeverEmptyString() = runBlocking {
        val validated = EntryValidator.validate(EntryDraft("Bank", "me", "", "", password = "", pin = "1234"))
        repo.insert((validated as ValidationResult.Valid).entry)
        val db = holder.database.value!!.openHelper.readableDatabase
        db.query("SELECT COUNT(*) FROM entries WHERE password = '' OR pin = ''").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0))
        }
    }

    @Test fun getByIdMissingReturnsNull() = runBlocking {
        assertNull(repo.getById(42))
    }

    @Test fun emptyOptionalFieldsAreStoredAsNullNeverEmptyString() = runBlocking {
        val validated = EntryValidator.validate(EntryDraft("Google", "nikola", "   ", "", "pw"))
        val id = repo.insert((validated as ValidationResult.Valid).entry)
        val e = repo.getById(id)!!
        assertNull(e.email)
        assertNull(e.phone)
        val db = holder.database.value!!.openHelper.readableDatabase
        db.query("SELECT COUNT(*) FROM entries WHERE username = '' OR email = '' OR phone = ''").use { c ->
            c.moveToFirst()
            assertEquals(0, c.getInt(0))
        }
    }

    @Test fun updateReplacesContentBumpsUpdatedAtKeepsCreatedAt() = runBlocking {
        val id = insertAt(1_000, entry("Google", "old"))
        now = 9_000
        assertTrue(repo.update(id, entry("Gmail", null, "new@b.co", null, "new-pw")))
        val e = repo.getById(id)!!
        assertEquals("Gmail", e.service)
        assertNull(e.username)
        assertEquals("new@b.co", e.email)
        assertEquals("new-pw", e.password)
        assertEquals(1_000, e.createdAt)
        assertEquals(9_000, e.updatedAt)
    }

    @Test fun updateMissingReturnsFalseAndChangesNothing() = runBlocking {
        insertAt(1_000, entry("Google"))
        assertFalse(repo.update(999, entry("X")))
        assertEquals(listOf("Google"), list().map { it.service })
    }

    @Test fun deleteRemovesOnlyThatEntry() = runBlocking {
        val a = insertAt(1, entry("A"))
        val b = insertAt(2, entry("B"))
        assertTrue(repo.delete(a))
        assertNull(repo.getById(a))
        assertEquals(listOf(b), list().map { it.id })
    }

    @Test fun deleteMissingReturnsFalse() = runBlocking {
        assertFalse(repo.delete(123))
    }

    // ---- ordering: service COLLATE NOCASE ASC, then updatedAt DESC ------------------------------

    @Test fun listIsSortedCaseInsensitivelyThenMostRecentlyUpdatedFirst() = runBlocking {
        insertAt(1, entry("facebook"))
        insertAt(2, entry("Google", "older"))
        insertAt(3, entry("apple"))
        insertAt(5, entry("google", "newer"))
        insertAt(4, entry("Instagram"))
        assertEquals(
            listOf("apple" to "user", "facebook" to "user", "google" to "newer", "Google" to "older", "Instagram" to "user"),
            list().map { it.service to it.username },
        )
    }

    @Test fun duplicateServiceNamesAreAllowed() = runBlocking {
        insertAt(1, entry("Google", "work"))
        insertAt(2, entry("Google", "personal"))
        assertEquals(listOf("personal", "work"), list().map { it.username })
    }

    @Test fun updatingAnEntryMovesItFirstAmongSameService() = runBlocking {
        val older = insertAt(1, entry("Google", "a"))
        insertAt(2, entry("Google", "b"))
        now = 10
        repo.update(older, entry("Google", "a"))
        assertEquals(listOf("a", "b"), list().map { it.username })
    }

    @Test fun emptyVaultEmitsEmptyList() = runBlocking {
        assertEquals(emptyList<Entry>(), list())
    }

    @Test fun flowEmitsAgainAfterChanges() = runBlocking {
        val firstSeen = CompletableDeferred<Unit>()
        val emissions = async(Dispatchers.Default) {
            withTimeout(10_000) {
                repo.observeEntries(SortMode.ALPHA_ASC).onEach { firstSeen.complete(Unit) }.take(2).toList()
            }
        }
        firstSeen.await()
        repo.insert(entry("Google"))
        val result = emissions.await()
        assertEquals(0, result[0].size)
        assertEquals(listOf("Google"), result[1].map { it.service })
    }

    // ---- locked: fail fast with VaultLockedException ---------------------------------------------

    @Test fun everyCallThrowsVaultLockedWhenNeverOpened() = runBlocking {
        val closedRepo = EntryRepository(VaultDatabaseHolder(opener = { DbFactory.open(context, it, name = null) }))
        assertLocked { closedRepo.observeEntries(SortMode.CUSTOM) }
        assertLocked { closedRepo.getById(1) }
        assertLocked { closedRepo.insert(entry("X")) }
        assertLocked { closedRepo.update(1, entry("X")) }
        assertLocked { closedRepo.delete(1) }
    }

    @Test fun everyCallThrowsVaultLockedAfterLock() = runBlocking {
        val id = repo.insert(entry("Google"))
        holder.close()
        assertFalse(holder.isOpen)
        assertLocked { repo.observeEntries(SortMode.ALPHA_ASC) }
        assertLocked { repo.getById(id) }
        assertLocked { repo.insert(entry("X")) }
        assertLocked { repo.update(id, entry("X")) }
        assertLocked { repo.delete(id) }
        assertLocked { repo.reorder(listOf(id)) }
    }

    @Test fun activeCollectionFailsWithVaultLockedWhenTheVaultLocks() = runBlocking {
        val firstSeen = CompletableDeferred<Unit>()
        val collector = async(Dispatchers.Default) {
            runCatching {
                withTimeout(10_000) { repo.observeEntries(SortMode.ALPHA_ASC).collect { firstSeen.complete(Unit) } }
            }.exceptionOrNull()
        }
        firstSeen.await()
        holder.close()
        val error = collector.await()
        assertTrue("got $error", error is VaultLockedException)
    }

    @Test fun holderOpenDoesNotWipeCallersDek() = runBlocking {
        assertFalse(dek.isWiped)
        assertEquals(32, dek.bytes().size)
    }

    // ---- v2 §2: sort modes, sortOrder, reorder ----------------------------------------------------

    private suspend fun seedForModes(): Map<String, Long> = mapOf(
        "facebook" to insertAt(1, entry("facebook")),
        "Google-older" to insertAt(2, entry("Google", "older")),
        "apple" to insertAt(3, entry("apple")),
        "google-newer" to insertAt(5, entry("google", "newer")),
        "Instagram" to insertAt(4, entry("Instagram")),
    )

    @Test fun descendingModeIsReverseAlphabeticalStillNewestFirstWithinAName() = runBlocking {
        seedForModes()
        assertEquals(
            listOf("Instagram" to "user", "google" to "newer", "Google" to "older", "facebook" to "user", "apple" to "user"),
            list(SortMode.ALPHA_DESC).map { it.service to it.username },
        )
    }

    @Test fun customModeFollowsInsertionOrderAndNewEntriesLandLast() = runBlocking {
        val ids = seedForModes()
        assertEquals(
            listOf("facebook", "Google-older", "apple", "google-newer", "Instagram").map(ids::getValue),
            list(SortMode.CUSTOM).map { it.id },
        )
        assertEquals(listOf(0, 1, 2, 3, 4), list(SortMode.CUSTOM).map { it.sortOrder })
        val added = insertAt(6, entry("Aardvark")) // alphabetically first, but last in Custom
        assertEquals(added, list(SortMode.CUSTOM).last().id)
        assertEquals(added, list(SortMode.ALPHA_ASC).first().id)
    }

    @Test fun firstEntryInAnEmptyVaultGetsSortOrderZero() = runBlocking {
        val id = insertAt(1, entry("Only"))
        assertEquals(0, repo.getById(id)!!.sortOrder)
    }

    @Test fun newEntryAfterDeletesUsesMaxPlusOneAndGapsAreHarmless() = runBlocking {
        val a = insertAt(1, entry("A"))
        val b = insertAt(2, entry("B"))
        val c = insertAt(3, entry("C"))
        repo.delete(b)
        repo.delete(c)
        val d = insertAt(4, entry("D"))
        assertEquals(1, repo.getById(d)!!.sortOrder)
        repo.delete(a)
        val e = insertAt(5, entry("E"))
        assertEquals(listOf(d, e), list(SortMode.CUSTOM).map { it.id })
    }

    @Test fun updateKeepsSortOrder() = runBlocking {
        val a = insertAt(1, entry("A"))
        val b = insertAt(2, entry("B"))
        now = 9
        repo.update(a, entry("Z"))
        assertEquals(listOf(a, b), list(SortMode.CUSTOM).map { it.id })
    }

    @Test fun reorderSetsSortOrderToTheListIndex() = runBlocking {
        val ids = seedForModes()
        val wanted = listOf("Instagram", "apple", "google-newer", "facebook", "Google-older").map(ids::getValue)
        repo.reorder(wanted)
        assertEquals(wanted, list(SortMode.CUSTOM).map { it.id })
        assertEquals(listOf(0, 1, 2, 3, 4), list(SortMode.CUSTOM).map { it.sortOrder })
        // Alphabetical modes are unaffected.
        assertEquals("apple", list(SortMode.ALPHA_ASC).first().service)
    }

    @Test fun reorderEmitsOnceForTheWholeDrop() = runBlocking {
        val ids = seedForModes()
        val firstSeen = CompletableDeferred<Unit>()
        val emissions = async(Dispatchers.Default) {
            runCatching {
                withTimeout(3_000) {
                    repo.observeEntries(SortMode.CUSTOM).onEach { firstSeen.complete(Unit) }.take(3).toList()
                }
            }.getOrNull()
        }
        firstSeen.await()
        repo.reorder(ids.values.reversed())
        // One transaction → one invalidation → exactly one more emission (take(3) times out → null).
        assertNull(emissions.await())
        assertEquals(ids.values.reversed(), list(SortMode.CUSTOM).map { it.id })
    }

    @Test fun reorderSurvivesCloseAndReopen() = runBlocking {
        val name = "reorder-test-${System.nanoTime()}.db"
        val fileHolder = VaultDatabaseHolder(opener = { DbFactory.open(context, it, name = name) })
        val fileRepo = EntryRepository(fileHolder, clock = { now })
        try {
            fileHolder.open(dek)
            val a = fileRepo.insert(entry("A"))
            val b = fileRepo.insert(entry("B"))
            val c = fileRepo.insert(entry("C"))
            fileRepo.reorder(listOf(c, a, b))
            fileHolder.close()
            assertLocked { fileRepo.observeEntries(SortMode.CUSTOM) }

            fileHolder.open(dek)
            assertEquals(listOf(c, a, b), fileRepo.observeEntries(SortMode.CUSTOM).first().map { it.id })
            val d = fileRepo.insert(entry("D"))
            assertEquals(d, fileRepo.observeEntries(SortMode.CUSTOM).first().last().id)
        } finally {
            fileHolder.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun reorderWithAnUnknownIdLeavesTheOthersCorrect() = runBlocking {
        val a = insertAt(1, entry("A"))
        val b = insertAt(2, entry("B"))
        repo.reorder(listOf(b, 999, a))
        assertEquals(listOf(b, a), list(SortMode.CUSTOM).map { it.id })
    }
}
