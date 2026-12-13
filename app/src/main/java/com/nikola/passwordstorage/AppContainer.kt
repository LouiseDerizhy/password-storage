package com.nikola.passwordstorage

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import com.nikola.passwordstorage.core.crypto.DataStoreVaultKeyStore
import com.nikola.passwordstorage.core.crypto.DekVault
import com.nikola.passwordstorage.core.crypto.KeyManager
import com.nikola.passwordstorage.core.crypto.PinKdf
import com.nikola.passwordstorage.data.db.DbFactory
import com.nikola.passwordstorage.data.db.VaultDatabaseHolder
import com.nikola.passwordstorage.data.repo.EntryRepository

private val Context.vaultKeysDataStore by preferencesDataStore(name = "vault_keys")

/** Manual DI root (no Hilt). Everything is created lazily, off the startup path. */
public class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    public val dekVault: DekVault by lazy {
        DekVault(
            keys = KeyManager(),
            kdf = PinKdf(),
            store = DataStoreVaultKeyStore(appContext.vaultKeysDataStore),
        )
    }

    /** Opened with the DEK on unlock and closed on lock (by LockStateManager, next step). */
    public val databaseHolder: VaultDatabaseHolder by lazy {
        VaultDatabaseHolder(opener = { dek -> DbFactory.open(appContext, dek) })
    }

    public val entryRepository: EntryRepository by lazy { EntryRepository(databaseHolder) }
}
