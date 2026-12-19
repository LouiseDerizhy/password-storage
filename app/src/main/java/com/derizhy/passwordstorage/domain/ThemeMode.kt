package com.derizhy.passwordstorage.domain

/**
 * App theme choice (Settings → Appearance). Persisted by name in DataStore; default [SYSTEM].
 * Never rename a constant without migrating the stored value.
 */
public enum class ThemeMode {
    /** Follows the device's dark/light setting. */
    SYSTEM,
    LIGHT,
    DARK,
}
