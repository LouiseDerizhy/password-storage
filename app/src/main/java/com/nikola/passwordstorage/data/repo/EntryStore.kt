package com.nikola.passwordstorage.data.repo

import com.nikola.passwordstorage.domain.Entry
import com.nikola.passwordstorage.domain.SortMode
import com.nikola.passwordstorage.domain.ValidatedEntry
import kotlinx.coroutines.flow.Flow

/**
 * What the UI layer needs from the vault's entries. Implemented by [EntryRepository]; ViewModel
 * tests use a fake. Every call throws [VaultLockedException] while the vault is locked.
 */
public interface EntryStore {
    /** All entries in [mode]'s order (data-and-validation.md). */
    public fun observeEntries(mode: SortMode): Flow<List<Entry>>
    public suspend fun getById(id: Long): Entry?

    /** Returns the new id. The entry is placed last in Custom order. */
    public suspend fun insert(entry: ValidatedEntry): Long

    /** Returns false if entry [id] does not exist. */
    public suspend fun update(id: Long, entry: ValidatedEntry): Boolean

    /** Returns false if entry [id] did not exist. */
    public suspend fun delete(id: Long): Boolean

    /** Custom order after a drop: entry `idsInOrder[i]` gets position i. One transaction. */
    public suspend fun reorder(idsInOrder: List<Long>)
}
