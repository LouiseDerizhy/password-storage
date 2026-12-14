package com.nikola.passwordstorage.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room row (data-and-validation.md). The whole DB file is encrypted by SQLCipher with the DEK,
 * so there is no per-field encryption. Empty optional fields are NULL, never "".
 */
@Entity(tableName = "entries", indices = [Index("service")])
internal data class EntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val service: String,
    val username: String?,
    val email: String?,
    val phone: String?,
    val password: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** Position in Custom order (schema v2). The default must match MIGRATION_1_2's DEFAULT 0. */
    @ColumnInfo(defaultValue = "0") val sortOrder: Int = 0,
) {
    override fun toString(): String = "EntryEntity(id=$id, service=$service, <redacted>)"
}
