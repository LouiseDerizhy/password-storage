package com.derizhy.passwordstorage.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

/** Orderings per data-and-validation.md; `id` is always the deterministic final tie-breaker. */
@Dao
internal abstract class EntryDao {

    @Query("SELECT * FROM entries ORDER BY service COLLATE NOCASE ASC, updatedAt DESC, id ASC")
    abstract fun observeAlphaAsc(): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries ORDER BY service COLLATE NOCASE DESC, updatedAt DESC, id ASC")
    abstract fun observeAlphaDesc(): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries ORDER BY sortOrder ASC, id ASC")
    abstract fun observeCustom(): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries WHERE id = :id")
    abstract suspend fun getById(id: Long): EntryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insert(entity: EntryEntity): Long

    /** MAX(sortOrder) + 1, or 0 for an empty table. */
    @Query("SELECT COALESCE(MAX(sortOrder) + 1, 0) FROM entries")
    protected abstract suspend fun nextSortOrder(): Int

    /** Inserts [entity] at the end of Custom order. One transaction, so concurrent inserts never share a slot. */
    @Transaction
    open suspend fun insertLast(entity: EntryEntity): Long = insert(entity.copy(sortOrder = nextSortOrder()))

    /** Updates content and updatedAt; createdAt and sortOrder are never touched. Returns rows changed (0 or 1). */
    @Query(
        "UPDATE entries SET service = :service, username = :username, email = :email, " +
            "phone = :phone, password = :password, pin = :pin, updatedAt = :updatedAt WHERE id = :id",
    )
    abstract suspend fun update(
        id: Long,
        service: String,
        username: String?,
        email: String?,
        phone: String?,
        password: String?,
        pin: String?,
        updatedAt: Long,
    ): Int

    @Query("DELETE FROM entries WHERE id = :id")
    abstract suspend fun deleteById(id: Long): Int

    @Query("UPDATE entries SET sortOrder = :sortOrder WHERE id = :id")
    protected abstract suspend fun setSortOrder(id: Long, sortOrder: Int): Int

    /** Every entry in Custom order (export / import planning). */
    @Query("SELECT * FROM entries ORDER BY sortOrder ASC, id ASC")
    abstract suspend fun getAllCustom(): List<EntryEntity>

    @Query("DELETE FROM entries")
    protected abstract suspend fun deleteAll(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    protected abstract suspend fun insertAll(entities: List<EntryEntity>): List<Long>

    /** Import Replace: delete everything, insert [entities] with sortOrder = position. One transaction. */
    @Transaction
    open suspend fun replaceAll(entities: List<EntryEntity>) {
        deleteAll()
        insertAll(entities.mapIndexed { i, e -> e.copy(id = 0, sortOrder = i) })
    }

    /** Import Merge: append [entities] after the current last position, in order. One transaction. */
    @Transaction
    open suspend fun appendAll(entities: List<EntryEntity>) {
        val base = nextSortOrder()
        insertAll(entities.mapIndexed { i, e -> e.copy(id = 0, sortOrder = base + i) })
    }

    /** Custom order after a drop: sortOrder = index in [idsInOrder], all in one transaction. */
    @Transaction
    open suspend fun reorder(idsInOrder: List<Long>) {
        idsInOrder.forEachIndexed { index, id -> setSortOrder(id, index) }
    }
}
