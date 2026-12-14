package com.nikola.passwordstorage.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [EntryEntity::class], version = 2, exportSchema = true)
internal abstract class VaultDatabase : RoomDatabase() {
    abstract fun entryDao(): EntryDao

    internal companion object {
        /**
         * v1 → v2 (v2-features.md §2): adds `sortOrder` and seeds it with each row's 0-based
         * alphabetical rank (the A → Z order, `id` as the final tie-breaker), so Custom order starts
         * identical to A → Z. Runs inside Room's migration transaction: all or nothing.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN sortOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    UPDATE entries SET sortOrder = (
                        SELECT ranked.rank FROM (
                            SELECT id, ROW_NUMBER() OVER (
                                ORDER BY service COLLATE NOCASE ASC, updatedAt DESC, id ASC
                            ) - 1 AS rank
                            FROM entries
                        ) AS ranked
                        WHERE ranked.id = entries.id
                    )
                    """.trimIndent(),
                )
            }
        }

        /**
         * Every schema change bumps the version and adds a Migration here (schemas are exported to
         * app/schemas and committed). Never fall back to a destructive migration: it would wipe the vault.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)
    }
}
