package com.derizhy.passwordstorage.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.derizhy.passwordstorage.domain.SortMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The list's sort mode (v2-features.md §2), persisted in DataStore. Not secret, so it is readable
 * while locked. A missing or unknown value reads as [SortMode.ALPHA_ASC].
 */
public class SortModeStore internal constructor(private val dataStore: DataStore<Preferences>) {

    public val mode: Flow<SortMode> = dataStore.data
        .map { p -> p[SORT_MODE]?.let { name -> SortMode.entries.firstOrNull { it.name == name } } ?: SortMode.ALPHA_ASC }
        .distinctUntilChanged()

    public suspend fun setMode(mode: SortMode) {
        dataStore.edit { it[SORT_MODE] = mode.name }
    }

    private companion object {
        val SORT_MODE = stringPreferencesKey("sort_mode")
    }
}
