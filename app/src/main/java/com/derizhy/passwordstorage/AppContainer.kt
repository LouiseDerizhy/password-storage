package com.derizhy.passwordstorage

import android.content.Context
import androidx.datastore.preferences.preferencesDataStore
import com.derizhy.passwordstorage.core.backup.Argon2PassphraseKdf
import com.derizhy.passwordstorage.core.backup.BackupCrypto
import com.derizhy.passwordstorage.core.backup.ExportHandoff
import com.derizhy.passwordstorage.core.backup.ImportExecutor
import com.derizhy.passwordstorage.core.backup.ImportHandoff
import com.derizhy.passwordstorage.core.backup.PassphraseGenerator
import com.derizhy.passwordstorage.core.crypto.DataStoreVaultKeyStore
import com.derizhy.passwordstorage.core.crypto.DekVault
import com.derizhy.passwordstorage.core.crypto.KeyManager
import com.derizhy.passwordstorage.core.crypto.PinKdf
import com.derizhy.passwordstorage.core.security.AndroidMonotonicClock
import com.derizhy.passwordstorage.core.security.AutoLock
import com.derizhy.passwordstorage.core.security.ClipboardGuard
import com.derizhy.passwordstorage.core.security.DataStoreLockoutStore
import com.derizhy.passwordstorage.core.security.LockStateManager
import com.derizhy.passwordstorage.core.security.LockoutPolicy
import com.derizhy.passwordstorage.data.db.DbFactory
import com.derizhy.passwordstorage.data.db.VaultDatabaseHolder
import com.derizhy.passwordstorage.data.prefs.AppearanceStore
import com.derizhy.passwordstorage.data.prefs.SortModeStore
import com.derizhy.passwordstorage.i18n.AppLocales
import com.derizhy.passwordstorage.i18n.LanguageSettings
import com.derizhy.passwordstorage.data.repo.EntryRepository
import com.derizhy.passwordstorage.data.repo.EntryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

private val Context.vaultKeysDataStore by preferencesDataStore(name = "vault_keys")
private val Context.securityStateDataStore by preferencesDataStore(name = "security_state")
private val Context.appSettingsDataStore by preferencesDataStore(name = "app_settings")

/** Manual DI root (no Hilt). Everything is created lazily, off the startup path. */
public class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    /** Lives as long as the process. Used for lock-time DB close and clipboard timers. */
    public val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    public val dekVault: DekVault by lazy {
        DekVault(
            keys = KeyManager(),
            kdf = PinKdf(),
            store = DataStoreVaultKeyStore(appContext.vaultKeysDataStore),
        )
    }

    public val databaseHolder: VaultDatabaseHolder by lazy {
        VaultDatabaseHolder(opener = { dek -> DbFactory.open(appContext, dek) })
    }

    public val entryRepository: EntryStore by lazy { EntryRepository(databaseHolder) }

    /** List sort mode (non-secret setting). */
    public val sortModeStore: SortModeStore by lazy { SortModeStore(appContext.appSettingsDataStore) }

    /** Theme and language choice from Settings → Appearance. Not secret. */
    public val appearanceStore: AppearanceStore by lazy { AppearanceStore(appContext.appSettingsDataStore) }

    public val languageSettings: LanguageSettings by lazy { AppLocales(appContext, appearanceStore) }

    public val lockoutPolicy: LockoutPolicy by lazy {
        LockoutPolicy(
            store = DataStoreLockoutStore(appContext.securityStateDataStore),
            clock = AndroidMonotonicClock(appContext.contentResolver),
        )
    }

    public val lockStateManager: LockStateManager by lazy {
        LockStateManager(
            keys = dekVault,
            database = databaseHolder,
            lockout = lockoutPolicy,
            scope = applicationScope,
        )
    }

    public val autoLock: AutoLock by lazy { AutoLock(appContext, lockStateManager) }

    public val clipboardGuard: ClipboardGuard by lazy {
        ClipboardGuard(appContext, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))
    }

    /** Export file encryption (v2-features.md §3): Argon2id + AES-256-GCM with an export passphrase. */
    public val backupCrypto: BackupCrypto by lazy { BackupCrypto(Argon2PassphraseKdf(PinKdf())) }

    public val passphraseGenerator: PassphraseGenerator by lazy { PassphraseGenerator() }

    /** Holds the finished export file while the save picker is open (the app locks meanwhile). */
    public val exportHandoff: ExportHandoff by lazy { ExportHandoff() }

    /** Holds the picked, checked import file while the app is locked by the open picker. */
    public val importHandoff: ImportHandoff by lazy { ImportHandoff() }

    /** Writes an import plan in one DB transaction (v2-features.md §4.8). */
    public val importExecutor: ImportExecutor by lazy { ImportExecutor(entryRepository, sortModeStore) }
}
