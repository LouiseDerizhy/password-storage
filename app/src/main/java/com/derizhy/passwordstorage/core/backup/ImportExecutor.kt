package com.derizhy.passwordstorage.core.backup

import com.derizhy.passwordstorage.data.prefs.SortModeStore
import com.derizhy.passwordstorage.data.repo.EntryStore

/**
 * Writes an [ImportPlan] in ONE database transaction: all or nothing (v2-features.md §4.8).
 * Replace deletes every current entry and inserts the file's; Merge appends after the current
 * last position, in file order. Replace's sort mode is saved only after the transaction committed
 * (DataStore is not the database), so a failure can never leave the mode changed but the data not.
 */
public class ImportExecutor(
    private val entries: EntryStore,
    private val sortModes: SortModeStore,
) {
    /** Returns the number of entries written. Throws (with nothing written) if the transaction fails. */
    public suspend fun execute(plan: ImportPlan): Int {
        entries.importEntries(plan.rows, replaceAll = plan.mode == ImportMode.REPLACE)
        plan.sortMode?.let { sortModes.setMode(it) }
        return plan.importing
    }
}
