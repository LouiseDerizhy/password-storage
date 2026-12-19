package com.derizhy.passwordstorage.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.derizhy.passwordstorage.core.crypto.SecretBytes
import com.derizhy.passwordstorage.data.db.DbFactory
import com.derizhy.passwordstorage.data.db.VaultDatabaseHolder
import com.derizhy.passwordstorage.data.repo.EntryRepository
import com.derizhy.passwordstorage.domain.ValidatedEntry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.SecureRandom
import java.util.UUID

/** On-disk SQLCipher database: the file must be unreadable without the DEK. */
@RunWith(AndroidJUnit4::class)
class EncryptedDatabaseInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "test-vault-${UUID.randomUUID()}.db"
    private val dbFile: File get() = context.getDatabasePath(name)

    private fun randomDek() = SecretBytes(ByteArray(32).also(SecureRandom()::nextBytes))
    private fun holder() = VaultDatabaseHolder(opener = { DbFactory.open(context, it, name) })

    @After fun tearDown() {
        context.deleteDatabase(name)
    }

    @Test fun fileIsEncryptedAndContainsNoPlaintext() = runBlocking {
        val dek = randomDek()
        val holder = holder()
        holder.open(dek)
        EntryRepository(holder).insert(ValidatedEntry("PLAINTEXT-SERVICE-7f3a", "user", null, null, "PLAINTEXT-PASSWORD-9c1e"))
        holder.close()

        val bytes = dbFile.readBytes()
        assertTrue(bytes.size > 0)
        val header = String(bytes.copyOfRange(0, 16), Charsets.ISO_8859_1)
        assertFalse("plain SQLite header found", header.startsWith("SQLite format 3"))
        val asText = String(bytes, Charsets.ISO_8859_1)
        assertFalse(asText.contains("PLAINTEXT-PASSWORD-9c1e"))
        assertFalse(asText.contains("PLAINTEXT-SERVICE-7f3a"))
        assertFalse(asText.contains("CREATE TABLE"))
    }

    @Test fun dataSurvivesLockAndUnlockWithTheSameDek() = runBlocking {
        val dek = randomDek()
        val holder = holder()
        holder.open(dek)
        val id = EntryRepository(holder).insert(ValidatedEntry("Google", "nikola", null, null, "pw"))
        holder.close()

        holder.open(dek)
        val repo = EntryRepository(holder)
        assertEquals("nikola", repo.getById(id)!!.username)
        assertEquals(1, repo.observeEntries(com.derizhy.passwordstorage.domain.SortMode.ALPHA_ASC).first().size)
        holder.close()
    }

    @Test fun wrongDekCannotOpenTheDatabase() = runBlocking {
        val holder = holder()
        holder.open(randomDek())
        EntryRepository(holder).insert(ValidatedEntry("Google", "u", null, null, "pw"))
        holder.close()

        try {
            holder.open(randomDek())
            fail("database opened with the wrong key")
        } catch (expected: Exception) {
            // SQLCipher: "file is not a database"
        }
        assertFalse(holder.isOpen)
    }

    @Test fun noWalOrShmSideFilesAreCreated() = runBlocking {
        val holder = holder()
        holder.open(randomDek())
        EntryRepository(holder).insert(ValidatedEntry("Google", "u", null, null, "pw"))
        assertFalse(File(dbFile.path + "-wal").exists())
        assertFalse(File(dbFile.path + "-shm").exists())
        holder.close()
    }

    @Test fun openingTwiceIsANoOp() = runBlocking {
        val dek = randomDek()
        val holder = holder()
        holder.open(dek)
        holder.open(dek)
        assertTrue(holder.isOpen)
        holder.close()
        holder.close()
        assertFalse(holder.isOpen)
    }
}
