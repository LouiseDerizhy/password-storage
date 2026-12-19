package com.derizhy.passwordstorage.data.db

import com.derizhy.passwordstorage.core.crypto.SecretBytes
import com.derizhy.passwordstorage.core.security.DatabaseGate
import com.derizhy.passwordstorage.data.repo.VaultLockedException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

/**
 * The single place the database is opened and closed. It is open only while the vault is unlocked
 * (LockStateManager calls [open] on unlock and [close] on lock). The repository never opens it.
 */
public class VaultDatabaseHolder internal constructor(
    private val opener: (SecretBytes) -> VaultDatabase,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DatabaseGate {
    private val mutex = Mutex()
    private val current = MutableStateFlow<VaultDatabase?>(null)

    /** Detached on lock, not yet closed. */
    private val pendingClose = AtomicReference<VaultDatabase?>(null)

    internal val database: StateFlow<VaultDatabase?> = current.asStateFlow()

    public val isOpen: Boolean get() = current.value != null

    /** Opens the encrypted DB with [dek]. Does not take ownership of [dek]. No-op if already open. */
    override suspend fun open(dek: SecretBytes): Unit = mutex.withLock {
        if (current.value != null) return@withLock
        current.value = withContext(ioDispatcher) {
            pendingClose.getAndSet(null)?.close()
            opener(dek)
        }
    }

    /** Immediately makes every repository call throw [VaultLockedException]. Thread-safe, non-blocking. */
    override fun detach() {
        while (true) {
            val db = current.value ?: return
            if (current.compareAndSet(db, null)) {
                pendingClose.getAndSet(db)?.close()
                return
            }
        }
    }

    /** Detaches (if still attached) and closes the DB. */
    override suspend fun close(): Unit = mutex.withLock {
        detach()
        val db = pendingClose.getAndSet(null) ?: return@withLock
        withContext(ioDispatcher) { db.close() }
    }

    internal fun requireOpen(): VaultDatabase = current.value ?: throw VaultLockedException()
}
