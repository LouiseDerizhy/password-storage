package com.derizhy.passwordstorage.ui.export

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.derizhy.passwordstorage.App
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.core.backup.ExportOutcome
import kotlinx.coroutines.launch

/**
 * Shows the result of the last export ("Exported N passwords", a write failure, or a cancelled
 * picker) once, on whichever vault screen is visible when it arrives. The save picker usually
 * locks the app, so this is typically the list right after unlocking again.
 */
@Composable
internal fun ExportOutcomeSnackbar(snackbar: SnackbarHostState) {
    val handoff = (LocalContext.current.applicationContext as App).container.exportHandoff
    val outcome by handoff.outcome.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    // Shown from a remembered scope: consuming the outcome must not cancel the snackbar.
    val scope = rememberCoroutineScope()
    LaunchedEffect(outcome) {
        if (outcome == null) return@LaunchedEffect
        val text = when (val taken = handoff.consumeOutcome()) {
            null -> return@LaunchedEffect
            is ExportOutcome.Exported -> resources.getQuantityString(R.plurals.export_done, taken.count, taken.count)
            ExportOutcome.Failed -> resources.getString(R.string.export_write_failed)
            ExportOutcome.Cancelled -> resources.getString(R.string.export_cancelled)
        }
        scope.launch { snackbar.showSnackbar(text) }
    }
}
