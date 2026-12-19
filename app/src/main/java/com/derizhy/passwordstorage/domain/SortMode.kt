package com.derizhy.passwordstorage.domain

/**
 * How the vault list is ordered (v2-features.md §2). Persisted in DataStore; default [ALPHA_ASC].
 * Stored by name: never rename a constant without a migration of the stored value.
 */
public enum class SortMode {
    /** Service A → Z ignoring case, then most recently updated first. */
    ALPHA_ASC,

    /** Service Z → A ignoring case, then most recently updated first. */
    ALPHA_DESC,

    /** The user's drag-and-drop order (`sortOrder`). */
    CUSTOM,
}
