package com.derizhy.passwordstorage.core.security

import android.content.ContentResolver
import android.os.SystemClock
import android.provider.Settings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.flow.first

/** Lockout counter persisted in DataStore (security.md §3). Not secret. */
internal class DataStoreLockoutStore(private val dataStore: DataStore<Preferences>) : LockoutStore {

    override suspend fun read(): LockoutRecord {
        val p = dataStore.data.first()
        return LockoutRecord(
            failedAttempts = p[FAILED] ?: 0,
            lockoutEndsAtElapsed = p[ENDS_AT],
            lockoutDurationMillis = p[DURATION] ?: 0,
            bootCount = p[BOOT],
        )
    }

    override suspend fun write(record: LockoutRecord) {
        dataStore.edit { p ->
            p[FAILED] = record.failedAttempts
            p[DURATION] = record.lockoutDurationMillis
            if (record.lockoutEndsAtElapsed != null) p[ENDS_AT] = record.lockoutEndsAtElapsed else p.remove(ENDS_AT)
            if (record.bootCount != null) p[BOOT] = record.bootCount else p.remove(BOOT)
        }
    }

    private companion object {
        val FAILED = intPreferencesKey("lockout_failed_attempts")
        val ENDS_AT = longPreferencesKey("lockout_ends_at_elapsed")
        val DURATION = longPreferencesKey("lockout_duration_ms")
        val BOOT = intPreferencesKey("lockout_boot_count")
    }
}

internal class AndroidMonotonicClock(private val resolver: ContentResolver) : MonotonicClock {
    override fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()

    override fun bootCount(): Int? =
        Settings.Global.getInt(resolver, Settings.Global.BOOT_COUNT, -1).takeIf { it >= 0 }
}
