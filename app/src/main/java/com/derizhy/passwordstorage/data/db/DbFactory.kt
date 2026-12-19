package com.derizhy.passwordstorage.data.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import com.derizhy.passwordstorage.core.crypto.SecretBytes
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** Builds the SQLCipher-encrypted Room database. Blocking: call from Dispatchers.IO. */
internal object DbFactory {
    const val DB_NAME: String = "vault.db"

    /**
     * Opens the database keyed by [dek] (not consumed; the caller still owns and wipes it).
     * The database is opened eagerly so a wrong key fails here, not at the first query, and so the
     * key copy can be wiped right away. [name] = null gives an in-memory database (tests).
     */
    fun open(context: Context, dek: SecretBytes, name: String? = DB_NAME): VaultDatabase {
        val key = SqlCipherKey.rawKeyLiteral(dek.bytes())
        try {
            val builder = if (name == null) {
                Room.inMemoryDatabaseBuilder(context.applicationContext, VaultDatabase::class.java)
            } else {
                Room.databaseBuilder(context.applicationContext, VaultDatabase::class.java, name)
            }
            val db = builder
                // clearPassphrase = true: SQLCipher zeroes the key array after opening.
                .openHelperFactory(SupportOpenHelperFactory(key, null, true))
                // Single connection (no WAL pool), so the key is never needed again after open.
                .setJournalMode(RoomDatabase.JournalMode.TRUNCATE)
                .addMigrations(*VaultDatabase.MIGRATIONS)
                .build()
            try {
                db.openHelper.writableDatabase
            } catch (t: Throwable) {
                db.close()
                throw t
            }
            return db
        } finally {
            key.fill(0)
        }
    }
}
