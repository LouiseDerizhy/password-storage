package com.nikola.passwordstorage.data.db

import com.nikola.passwordstorage.core.crypto.SecretBytes
import com.nikola.passwordstorage.data.repo.VaultLockedException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The single place the database is opened and closed. It is open only while the vault is unlocked
 * (LockStateManager calls [open] on unlock and [close] on lock). The repository never opens it.
 */
public class VaultDatabaseHolder internal constructor(
    private val opener: (SecretBytes) -> VaultDatabase,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private val current = MutableStateFlow<VaultDatabase?>(null)

    internal val database: StateFlow<VaultDatabase?> = current.asStateFlow()

    public val isOpen: Boolean get() = current.value != null

    /** Opens the encrypted DB with [dek]. Does not take ownership of [dek]. No-op if already open. */
    public suspend fun open(dek: SecretBytes): Unit = mutex.withLock {
        if (current.value != null) return@withLock
        current.value = withContext(ioDispatcher) { opener(dek) }
    }

    /** Closes the DB. Afterwards every repository call throws [VaultLockedException]. */
    public suspend fun close(): Unit = mutex.withLock {
        val db = current.value ?: return@withLock
        current.value = null
        withContext(ioDispatcher) { db.close() }
    }

    internal fun requireOpen(): VaultDatabase = current.value ?: throw VaultLockedException()
}
