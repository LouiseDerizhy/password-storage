package com.derizhy.passwordstorage.data.prefs

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.derizhy.passwordstorage.domain.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Appearance preferences (theme), persisted in DataStore. Not secret, so readable while locked
 * (the Lock screen is themed too). A missing or unknown value reads as the default.
 */
public class AppearanceStore internal constructor(private val dataStore: DataStore<Preferences>) {

    public val themeMode: Flow<ThemeMode> = dataStore.data
        .map { p -> p[THEME_MODE]?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.SYSTEM }
        .distinctUntilChanged()

    public suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[THEME_MODE] = mode.name }
    }

    private companion object {
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }
}
