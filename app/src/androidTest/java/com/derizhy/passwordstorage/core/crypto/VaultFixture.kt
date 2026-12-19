package com.derizhy.passwordstorage.core.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Isolated vault per test: unique Keystore alias prefix and DataStore file, all removed in close().
 * Never touches the app's real device_wrap / bio_wrap keys or vault_keys store.
 */
internal class VaultFixture : AutoCloseable {
    val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val id = UUID.randomUUID().toString().take(8)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val file = File(context.filesDir, "test-vault-$id.preferences_pb")

    val keys = KeyManager(aliasPrefix = "test_${id}_")
    val store = DataStoreVaultKeyStore(PreferenceDataStoreFactory.create(scope = scope, produceFile = { file }))
    val kdf = PinKdf()

    /** Fixed, cheap params so most tests don't pay for calibration. */
    fun vault(calibrate: () -> Argon2Params = { FAST_PARAMS }) =
        DekVault(keys = keys, kdf = kdf, store = store, calibrate = calibrate)

    fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /**
     * Test stand-in for bio_wrap at the same alias WITHOUT user-auth, so the biometric wrap/unwrap
     * path can run without a fingerprint. Production keys always come from KeyManager.createBioWrapKey.
     */
    fun createNonAuthBioTestKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(
            keys.bioAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }

    override fun close() {
        keys.deleteAllKeys()
        scope.cancel()
        file.delete()
    }

    companion object {
        val FAST_PARAMS = Argon2Params(memoryKiB = 8 * 1024, iterations = 1, parallelism = 1)
        fun pin(digits: String): CharArray = digits.toCharArray()
    }
}
