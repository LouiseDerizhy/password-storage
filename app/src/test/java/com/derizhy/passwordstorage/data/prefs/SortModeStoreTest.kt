package com.derizhy.passwordstorage.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.derizhy.passwordstorage.domain.SortMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Test

class SortModeStoreTest {

    /**
     * In-memory DataStore. The file-backed one is not used here: on Windows JVMs its atomic
     * tmp-file rename fails intermittently on back-to-back writes (not an issue on Android).
     */
    private class MemoryDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    private val dataStore = MemoryDataStore()
    private val store = SortModeStore(dataStore)

    @Test fun `defaults to A to Z`() = runBlocking {
        assertEquals(SortMode.ALPHA_ASC, store.mode.first())
    }

    @Test fun `every mode round-trips and is stored by name`() = runBlocking {
        SortMode.entries.forEach { mode ->
            store.setMode(mode)
            assertEquals(mode, store.mode.first())
            assertEquals(mode.name, dataStore.data.first()[stringPreferencesKey("sort_mode")])
        }
    }

    @Test fun `unknown stored value falls back to A to Z`() = runBlocking {
        dataStore.edit { it[stringPreferencesKey("sort_mode")] = "SHUFFLE" }
        assertEquals(SortMode.ALPHA_ASC, store.mode.first())
    }
}
