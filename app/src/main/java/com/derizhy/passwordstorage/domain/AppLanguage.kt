package com.derizhy.passwordstorage.domain

/**
 * App language choice (Settings → Appearance). Persisted by name; default [SYSTEM], which uses the
 * device language when the app has it (English or Indonesian) and English otherwise.
 * [tag] is the BCP-47 tag, null for SYSTEM. Never rename a constant without migrating the stored value.
 */
public enum class AppLanguage(public val tag: String?) {
    SYSTEM(null),
    ENGLISH("en"),
    INDONESIAN("id"),
    ;

    public companion object {
        /** Maps a locale language code to a choice. Android may report Indonesian as legacy "in". */
        public fun fromLanguageCode(code: String?): AppLanguage = when (code?.lowercase()) {
            "en" -> ENGLISH
            "id", "in" -> INDONESIAN
            else -> SYSTEM
        }
    }
}
