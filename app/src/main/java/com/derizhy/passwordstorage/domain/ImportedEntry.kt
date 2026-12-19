package com.derizhy.passwordstorage.domain

/** A validated entry from an export file, keeping the file's timestamps. Order = list position. */
public data class ImportedEntry(
    val entry: ValidatedEntry,
    val createdAt: Long,
    val updatedAt: Long,
) {
    override fun toString(): String = "ImportedEntry($entry)"
}
