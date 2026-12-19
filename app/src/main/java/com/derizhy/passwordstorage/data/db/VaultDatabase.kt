package com.derizhy.passwordstorage.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [EntryEntity::class], version = 3, exportSchema = true)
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
         * v2 → v3 (v3-features.md §1): adds `pin TEXT` and makes `password` nullable. SQLite can't
         * drop NOT NULL with ALTER, so the table is recreated with the v3 schema (identical to
         * Room's 3.json createSql), every row copied with the same id and values (pin = NULL), the
         * old table dropped, the new one renamed, and the `service` index recreated.
         *
         * The AUTOINCREMENT counter is carried over so ids of deleted entries are never reused.
         * Runs inside Room's migration transaction: all or nothing.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `entries_new` (" +
                        "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `service` TEXT NOT NULL, " +
                        "`username` TEXT, `email` TEXT, `phone` TEXT, `password` TEXT, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL DEFAULT 0, `pin` TEXT)",
                )
                db.execSQL(
                    "INSERT INTO `entries_new` " +
                        "(id, service, username, email, phone, password, createdAt, updatedAt, sortOrder, pin) " +
                        "SELECT id, service, username, email, phone, password, createdAt, updatedAt, sortOrder, NULL " +
                        "FROM `entries`",
                )
                db.execSQL("DELETE FROM sqlite_sequence WHERE name = 'entries_new'")
                db.execSQL(
                    "INSERT INTO sqlite_sequence (name, seq) " +
                        "SELECT 'entries_new', seq FROM sqlite_sequence WHERE name = 'entries'",
                )
                db.execSQL("DROP TABLE `entries`")
                db.execSQL("ALTER TABLE `entries_new` RENAME TO `entries`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_service` ON `entries` (`service`)")
            }
        }

        /**
         * Every schema change bumps the version and adds a Migration here (schemas are exported to
         * app/schemas and committed). Never fall back to a destructive migration: it would wipe the vault.
         */
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
    }
}
