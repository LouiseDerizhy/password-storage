package com.nikola.passwordstorage

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import com.nikola.passwordstorage.core.crypto.DataStoreVaultKeyStore
import com.nikola.passwordstorage.core.crypto.DekVault
import com.nikola.passwordstorage.core.crypto.KeyManager
import com.nikola.passwordstorage.core.crypto.PinKdf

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
}
