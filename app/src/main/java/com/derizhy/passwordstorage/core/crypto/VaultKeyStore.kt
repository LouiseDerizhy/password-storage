package com.derizhy.passwordstorage.core.crypto

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import java.util.Base64

/** PIN path material. None of it is secret on its own (security.md §1). */
internal class StoredPinWrap(
    val salt: ByteArray,
    val params: Argon2Params,
    /** AES-GCM(device_wrap, iv_inner ‖ AES-GCM(KEK_pin, DEK)). */
    val outer: Gcm.Box,
)

/** Biometric path material: AES-GCM(bio_wrap, DEK). Present ⇔ biometric unlock enabled. */
internal class StoredBioWrap(val box: Gcm.Box)

internal interface VaultKeyStore {
    suspend fun readPinWrap(): StoredPinWrap?
    suspend fun writePinWrap(wrap: StoredPinWrap)
    suspend fun readBioWrap(): StoredBioWrap?
    suspend fun writeBioWrap(wrap: StoredBioWrap)
    suspend fun clearBioWrap()
}

/**
 * DataStore (Preferences) implementation, format v1. Values are Base64. An unknown format version
 * or a malformed value is reported as an exception, never silently treated as "not set up".
 */
internal class DataStoreVaultKeyStore(private val dataStore: DataStore<Preferences>) : VaultKeyStore {

    override suspend fun readPinWrap(): StoredPinWrap? {
        val p = dataStore.data.first()
        val version = p[FORMAT_VERSION] ?: return null
        check(version == CURRENT_FORMAT) { "Unsupported vault key format v$version" }
        return StoredPinWrap(
            salt = p.bytes(PIN_SALT),
            params = Argon2Params(p.int(ARGON2_M_KIB), p.int(ARGON2_T), p.int(ARGON2_P)),
            outer = Gcm.Box(p.bytes(PIN_OUTER_IV), p.bytes(PIN_OUTER_CT)),
        )
    }

    override suspend fun writePinWrap(wrap: StoredPinWrap) {
        dataStore.edit { p ->
            p[PIN_SALT] = b64(wrap.salt)
            p[ARGON2_M_KIB] = wrap.params.memoryKiB
            p[ARGON2_T] = wrap.params.iterations
            p[ARGON2_P] = wrap.params.parallelism
            p[PIN_OUTER_IV] = b64(wrap.outer.iv)
            p[PIN_OUTER_CT] = b64(wrap.outer.ct)
            p[FORMAT_VERSION] = CURRENT_FORMAT // written last within the same atomic edit
        }
    }

    override suspend fun readBioWrap(): StoredBioWrap? {
        val p = dataStore.data.first()
        val iv = p[BIO_IV] ?: return null
        val ct = p[BIO_CT] ?: return null
        return StoredBioWrap(Gcm.Box(unb64(iv), unb64(ct)))
    }

    override suspend fun writeBioWrap(wrap: StoredBioWrap) {
        dataStore.edit { p ->
            p[BIO_IV] = b64(wrap.box.iv)
            p[BIO_CT] = b64(wrap.box.ct)
        }
    }

    override suspend fun clearBioWrap() {
        dataStore.edit { p ->
            p.remove(BIO_IV)
            p.remove(BIO_CT)
        }
    }

    private fun Preferences.bytes(key: Preferences.Key<String>): ByteArray =
        unb64(checkNotNull(this[key]) { "Vault key store missing ${key.name}" })

    private fun Preferences.int(key: Preferences.Key<Int>): Int =
        checkNotNull(this[key]) { "Vault key store missing ${key.name}" }

    private companion object {
        const val CURRENT_FORMAT = 1
        val FORMAT_VERSION = intPreferencesKey("vault_format_version")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val ARGON2_M_KIB = intPreferencesKey("argon2_memory_kib")
        val ARGON2_T = intPreferencesKey("argon2_iterations")
        val ARGON2_P = intPreferencesKey("argon2_parallelism")
        val PIN_OUTER_IV = stringPreferencesKey("pin_wrap_iv")
        val PIN_OUTER_CT = stringPreferencesKey("pin_wrap_ct")
        val BIO_IV = stringPreferencesKey("bio_wrap_iv")
        val BIO_CT = stringPreferencesKey("bio_wrap_ct")

        fun b64(b: ByteArray): String = Base64.getEncoder().encodeToString(b)
        fun unb64(s: String): ByteArray = Base64.getDecoder().decode(s)
    }
}
