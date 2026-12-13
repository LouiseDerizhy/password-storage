package com.nikola.passwordstorage.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
internal interface EntryDao {

    /** Ordering per data-and-validation.md; `id` is only a deterministic final tie-breaker. */
    @Query("SELECT * FROM entries ORDER BY service COLLATE NOCASE ASC, updatedAt DESC, id ASC")
    fun observeAll(): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun getById(id: Long): EntryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: EntryEntity): Long

    /** Updates content and updatedAt; createdAt is never touched. Returns rows changed (0 or 1). */
    @Query(
        "UPDATE entries SET service = :service, username = :username, email = :email, " +
            "phone = :phone, password = :password, updatedAt = :updatedAt WHERE id = :id",
    )
    suspend fun update(
        id: Long,
        service: String,
        username: String?,
        email: String?,
        phone: String?,
        password: String,
        updatedAt: Long,
    ): Int

    @Query("DELETE FROM entries WHERE id = :id")
    suspend fun deleteById(id: Long): Int
}
