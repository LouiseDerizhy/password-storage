package com.derizhy.passwordstorage.data.prefs

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.derizhy.passwordstorage.domain.ThemeMode
import com.derizhy.passwordstorage.ui.MemoryDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceStoreTest {
    private val dataStore = MemoryDataStore()
    private val store = AppearanceStore(dataStore)

    @Test fun `theme defaults to system`() = runBlocking {
        assertEquals(ThemeMode.SYSTEM, store.themeMode.first())
    }

    @Test fun `every theme round-trips and is stored by name`() = runBlocking {
        ThemeMode.entries.forEach { mode ->
            store.setThemeMode(mode)
            assertEquals(mode, store.themeMode.first())
            assertEquals(mode.name, dataStore.data.first()[stringPreferencesKey("theme_mode")])
        }
    }

    @Test fun `unknown stored theme reads as system`() = runBlocking {
        dataStore.edit { it[stringPreferencesKey("theme_mode")] = "SEPIA" }
        assertEquals(ThemeMode.SYSTEM, store.themeMode.first())
    }
}
