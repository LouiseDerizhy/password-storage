package com.nikola.passwordstorage.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nikola.passwordstorage.data.db.SqlCipherKey
import com.nikola.passwordstorage.data.db.VaultDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.security.SecureRandom

/**
 * v2-features.md §2: MIGRATION_1_2 on a real SQLCipher database. The helper also validates the
 * migrated schema against the exported 2.json, so a mismatch with the entity fails here.
 */
@RunWith(AndroidJUnit4::class)
class MigrationInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val dbName = "migration-test.db"

    // clearPassphrase = false: the helper opens the file several times with the same factory.
    private val key = SqlCipherKey.rawKeyLiteral(ByteArray(32).also(SecureRandom()::nextBytes))

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation,
        VaultDatabase::class.java,
        emptyList(),
        SupportOpenHelperFactory(key, null, false),
    )

    @After fun tearDown() {
        instrumentation.targetContext.deleteDatabase(dbName)
        key.fill(0)
    }

    private fun SupportSQLiteDatabase.insertV1(
        service: String,
        updatedAt: Long,
        username: String? = "u",
        email: String? = null,
        phone: String? = null,
        password: String = "pw-$service-$updatedAt",
    ): Long = insert(
        "entries",
        SQLiteDatabase.CONFLICT_ABORT,
        ContentValues().apply {
            put("service", service)
            put("username", username)
            put("email", email)
            put("phone", phone)
            put("password", password)
            put("createdAt", 1L)
            put("updatedAt", updatedAt)
        },
    )

    private class Row(
        val id: Long, val service: String, val username: String?, val email: String?, val phone: String?,
        val password: String, val createdAt: Long, val updatedAt: Long, val sortOrder: Int,
    )

    private fun SupportSQLiteDatabase.rows(): List<Row> =
        query("SELECT id, service, username, email, phone, password, createdAt, updatedAt, sortOrder FROM entries ORDER BY id").use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        Row(
                            c.getLong(0), c.getString(1), c.getStringOrNull(2), c.getStringOrNull(3),
                            c.getStringOrNull(4), c.getString(5), c.getLong(6), c.getLong(7), c.getInt(8),
                        ),
                    )
                }
            }
        }

    private fun android.database.Cursor.getStringOrNull(i: Int): String? = if (isNull(i)) null else getString(i)

    @Test fun migration1To2PreservesDataAndSeedsAlphabeticalSortOrder() {
        val ids = helper.createDatabase(dbName, 1).use { db ->
            mapOf(
                "instagram" to db.insertV1("instagram", updatedAt = 10),
                "Google-old" to db.insertV1("Google", updatedAt = 5, username = null, email = "a@b.co"),
                "google-new" to db.insertV1("google", updatedAt = 9, username = null, phone = "+6281234567"),
                "bank" to db.insertV1("bank", updatedAt = 1, password = "  spaced  "),
                "Zeta" to db.insertV1("Zeta", updatedAt = 3),
                "Google-tie" to db.insertV1("GOOGLE", updatedAt = 5), // same name+time as Google-old: id breaks the tie
            )
        }

        val db = helper.runMigrationsAndValidate(dbName, 2, true, VaultDatabase.MIGRATION_1_2)
        val rows = db.rows().associateBy { it.id }
        db.close()

        // A→Z ignoring case, then most recently updated first, then id.
        val expected = listOf("bank", "google-new", "Google-old", "Google-tie", "instagram", "Zeta")
        expected.forEachIndexed { rank, name -> assertEquals(name, rank, rows.getValue(ids.getValue(name)).sortOrder) }

        // Every other column is untouched.
        assertEquals(6, rows.size)
        with(rows.getValue(ids.getValue("Google-old"))) {
            assertEquals("Google", service)
            assertNull(username)
            assertEquals("a@b.co", email)
            assertNull(phone)
            assertEquals("pw-Google-5", password)
            assertEquals(1L, createdAt)
            assertEquals(5L, updatedAt)
        }
        assertEquals("+6281234567", rows.getValue(ids.getValue("google-new")).phone)
        assertEquals("  spaced  ", rows.getValue(ids.getValue("bank")).password)
    }

    @Test fun migration1To2OnAnEmptyVault() {
        helper.createDatabase(dbName, 1).close()
        val db = helper.runMigrationsAndValidate(dbName, 2, true, VaultDatabase.MIGRATION_1_2)
        assertEquals(0, db.rows().size)
        db.close()
    }

    @Test fun rowsAddedAfterMigrationDefaultToZeroAtSqlLevel() {
        helper.createDatabase(dbName, 1).close()
        val db = helper.runMigrationsAndValidate(dbName, 2, true, VaultDatabase.MIGRATION_1_2)
        db.insertV1("New", updatedAt = 1)
        assertEquals(0, db.rows().single().sortOrder)
        db.close()
    }
}
