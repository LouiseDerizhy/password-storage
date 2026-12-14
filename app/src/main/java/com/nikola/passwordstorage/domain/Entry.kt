package com.nikola.passwordstorage.domain

/**
 * A stored vault entry (domain model; Room's EntryEntity is separate and mapped in the repository).
 * Optional identity fields are `null` when empty, never "". Timestamps are epoch millis.
 *
 * toString() is redacted: an entry must never leak its password (or identity) into logs.
 */
public data class Entry(
    val id: Long,
    val service: String,
    val username: String?,
    val email: String?,
    val phone: String?,
    val password: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** Position in Custom order (relative; gaps are fine). */
    val sortOrder: Int = 0,
) {
    override fun toString(): String = "Entry(id=$id, service=$service, <redacted>)"
}

/** Raw, unvalidated form input from the Add/Edit screen. Empty fields are "". */
public data class EntryDraft(
    val service: String,
    val username: String,
    val email: String,
    val phone: String,
    val password: String,
) {
    override fun toString(): String = "EntryDraft(<redacted>)"
}
