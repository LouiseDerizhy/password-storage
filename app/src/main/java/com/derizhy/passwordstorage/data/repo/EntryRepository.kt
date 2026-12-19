package com.derizhy.passwordstorage.data.repo

import com.derizhy.passwordstorage.data.db.EntryDao
import com.derizhy.passwordstorage.data.db.EntryEntity
import com.derizhy.passwordstorage.data.db.VaultDatabaseHolder
import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.ImportedEntry
import com.derizhy.passwordstorage.domain.SortMode
import com.derizhy.passwordstorage.domain.ValidatedEntry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * The only class that talks to [EntryDao] (architecture.md). Accepts only [ValidatedEntry], so
 * unvalidated input (or "" instead of null) cannot reach the database.
 *
 * Every call fails fast with [VaultLockedException] while the vault is locked; it never opens the
 * database itself.
 */
public class EntryRepository(
    private val holder: VaultDatabaseHolder,
    private val clock: () -> Long = System::currentTimeMillis,
) : EntryStore {

    /**
     * All entries in [mode]'s order. Throws immediately if locked; an active collection fails with
     * [VaultLockedException] when the vault locks.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeEntries(mode: SortMode): Flow<List<Entry>> {
        holder.requireOpen()
        return holder.database.flatMapLatest { db ->
            db?.entryDao()?.observe(mode)?.map { rows -> rows.map(EntryEntity::toDomain) }
                ?: flow { throw VaultLockedException() }
        }
    }

    private fun EntryDao.observe(mode: SortMode): Flow<List<EntryEntity>> = when (mode) {
        SortMode.ALPHA_ASC -> observeAlphaAsc()
        SortMode.ALPHA_DESC -> observeAlphaDesc()
        SortMode.CUSTOM -> observeCustom()
    }

    override suspend fun getById(id: Long): Entry? = withDao { it.getById(id)?.toDomain() }

    /** Inserts a new entry, last in Custom order; createdAt = updatedAt = now. Returns the new id. */
    override suspend fun insert(entry: ValidatedEntry): Long = withDao { dao ->
        val now = clock()
        dao.insertLast(
            EntryEntity(
                service = entry.service,
                username = entry.username,
                email = entry.email,
                phone = entry.phone,
                password = entry.password,
                pin = entry.pin,
                createdAt = now,
                updatedAt = now,
            ),
        )
    }

    /** Replaces the content of entry [id] and bumps updatedAt. Returns false if it does not exist. */
    override suspend fun update(id: Long, entry: ValidatedEntry): Boolean = withDao { dao ->
        dao.update(
            id = id,
            service = entry.service,
            username = entry.username,
            email = entry.email,
            phone = entry.phone,
            password = entry.password,
            pin = entry.pin,
            updatedAt = clock(),
        ) == 1
    }

    /** Permanently deletes entry [id]. Returns false if it did not exist. */
    override suspend fun delete(id: Long): Boolean = withDao { it.deleteById(id) == 1 }

    /** Persists a drag-and-drop result in one transaction. Unknown ids are ignored. */
    override suspend fun reorder(idsInOrder: List<Long>): Unit = withDao { it.reorder(idsInOrder) }

    override suspend fun snapshot(): List<Entry> = withDao { dao -> dao.getAllCustom().map(EntryEntity::toDomain) }

    override suspend fun importEntries(rows: List<ImportedEntry>, replaceAll: Boolean): Unit = withDao { dao ->
        val entities = rows.map { row ->
            EntryEntity(
                service = row.entry.service,
                username = row.entry.username,
                email = row.entry.email,
                phone = row.entry.phone,
                password = row.entry.password,
                pin = row.entry.pin,
                createdAt = row.createdAt,
                updatedAt = row.updatedAt,
            )
        }
        if (replaceAll) dao.replaceAll(entities) else dao.appendAll(entities)
    }

    /** Runs [block] on the open DB; a DB closed mid-call (lock race) surfaces as VaultLockedException. */
    private suspend fun <T> withDao(block: suspend (EntryDao) -> T): T {
        val dao = holder.requireOpen().entryDao()
        return try {
            block(dao)
        } catch (e: IllegalStateException) {
            if (!holder.isOpen && e !is VaultLockedException) throw VaultLockedException() else throw e
        }
    }
}

internal fun EntryEntity.toDomain(): Entry = Entry(
    id = id,
    service = service,
    username = username,
    email = email,
    phone = phone,
    password = password,
    createdAt = createdAt,
    updatedAt = updatedAt,
    sortOrder = sortOrder,
    pin = pin,
)
