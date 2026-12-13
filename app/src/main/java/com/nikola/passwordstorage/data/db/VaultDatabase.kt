package com.nikola.passwordstorage.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration

@Database(entities = [EntryEntity::class], version = 1, exportSchema = true)
internal abstract class VaultDatabase : RoomDatabase() {
    abstract fun entryDao(): EntryDao

    internal companion object {
        /**
         * Every schema change bumps the version and adds a Migration here (schemas are exported to
         * app/schemas and committed). Never fall back to a destructive migration: it would wipe the vault.
         */
        val MIGRATIONS: Array<Migration> = emptyArray()
    }
}
