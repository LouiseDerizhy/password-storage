package com.derizhy.passwordstorage.core.backup

import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.EntryDraft
import com.derizhy.passwordstorage.domain.EntryValidator
import com.derizhy.passwordstorage.domain.ImportedEntry
import com.derizhy.passwordstorage.domain.SortMode
import com.derizhy.passwordstorage.domain.ValidatedEntry
import com.derizhy.passwordstorage.domain.ValidationResult
import java.util.Locale

public enum class ImportMode { MERGE, REPLACE }

/** "N passwords found · X duplicates · Y invalid (will be skipped)". Duplicates are as Merge counts them. */
public data class ImportPreview(val found: Int, val duplicates: Int, val invalid: Int)

/** What [ImportExecutor] will write. [rows] are in the order they will appear in Custom order. */
public class ImportPlan internal constructor(
    public val mode: ImportMode,
    public val rows: List<ImportedEntry>,
    /** Applied after the import: the file's mode for Replace, null (unchanged) for Merge. */
    public val sortMode: SortMode?,
    public val found: Int,
    public val duplicates: Int,
    public val invalid: Int,
    /** Entries the vault holds now; all of them are deleted by Replace. */
    public val replacing: Int,
) {
    public val importing: Int get() = rows.size

    override fun toString(): String = "ImportPlan($mode, importing=$importing, found=$found)"
}

/**
 * Pure planning (v2-features.md §4, v3-features.md §3). Every file entry goes through
 * [EntryValidator] (trimmed, normalized, length-limited; password and PIN untouched); invalid ones
 * are skipped and counted. A format version 1 entry must also have a password and no PIN, as the
 * v1 format had no PIN.
 *
 * - Merge: skips exact duplicates of a current entry or of an earlier entry in the same file
 *   (service compared ignoring case; username, email, phone, password and PIN exact, after
 *   normalization); keeps file order; leaves the sort mode alone.
 * - Replace: keeps every valid entry, ordered by the file's sortOrder (file order breaks ties), and
 *   applies the file's sort mode.
 */
public object ImportPlanner {

    public fun preview(payload: ExportPayload, current: List<Entry>, version: Int): ImportPreview {
        val plan = plan(payload, current, ImportMode.MERGE, version)
        return ImportPreview(plan.found, plan.duplicates, plan.invalid)
    }

    /** [version] is the file's format version (from [DecryptResult.Success.version]). */
    public fun plan(payload: ExportPayload, current: List<Entry>, mode: ImportMode, version: Int): ImportPlan {
        require(version in ExportFormat.MIN_VERSION..ExportFormat.VERSION) { "Unsupported version $version" }
        val valid = ArrayList<Pair<ExportEntry, ImportedEntry>>(payload.entries.size)
        var invalid = 0
        for (e in payload.entries) {
            if (version == 1 && (e.password == null || e.pin != null)) {
                invalid++
                continue
            }
            val result = EntryValidator.validate(
                EntryDraft(
                    e.service, e.username.orEmpty(), e.email.orEmpty(), e.phone.orEmpty(),
                    password = e.password.orEmpty(),
                    pin = e.pin.orEmpty(),
                ),
            )
            when (result) {
                is ValidationResult.Valid -> valid += e to ImportedEntry(result.entry, e.createdAt, e.updatedAt)
                is ValidationResult.Invalid -> invalid++
            }
        }

        val seen = current.mapTo(HashSet()) { DuplicateKey.of(it.service, it.username, it.email, it.phone, it.password, it.pin) }
        val unique = valid.filter { (_, row) -> seen.add(DuplicateKey.of(row.entry)) }
        val duplicates = valid.size - unique.size

        val rows = when (mode) {
            ImportMode.MERGE -> unique.map { it.second }
            ImportMode.REPLACE -> valid.sortedBy { it.first.sortOrder }.map { it.second } // stable sort
        }
        return ImportPlan(
            mode = mode,
            rows = rows,
            sortMode = if (mode == ImportMode.REPLACE) payload.sortMode else null,
            found = payload.entries.size,
            duplicates = duplicates,
            invalid = invalid,
            replacing = current.size,
        )
    }

    private data class DuplicateKey(
        val service: String,
        val username: String?,
        val email: String?,
        val phone: String?,
        val password: String?,
        val pin: String?,
    ) {
        override fun toString(): String = "DuplicateKey(<redacted>)"

        companion object {
            fun of(service: String, username: String?, email: String?, phone: String?, password: String?, pin: String?) =
                DuplicateKey(service.lowercase(Locale.ROOT), username, email, phone, password, pin)

            fun of(e: ValidatedEntry) = of(e.service, e.username, e.email, e.phone, e.password, e.pin)
        }
    }
}

/** Builds the export plaintext from the vault in Custom order (sortOrder = position; no ids). */
public object ExportPayloads {
    public fun build(customOrder: List<Entry>, sortMode: SortMode): ExportPayload = ExportPayload(
        sortMode = sortMode,
        entries = customOrder.mapIndexed { i, e ->
            ExportEntry(e.service, e.username, e.email, e.phone, e.password, e.createdAt, e.updatedAt, sortOrder = i, pin = e.pin)
        },
    )
}
