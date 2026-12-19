package com.derizhy.passwordstorage.ui.importing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.derizhy.passwordstorage.App
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.core.backup.ImportFileError
import com.derizhy.passwordstorage.core.backup.ImportMode
import com.derizhy.passwordstorage.ui.components.BackIconButton
import com.derizhy.passwordstorage.ui.components.ConfirmDialog
import com.derizhy.passwordstorage.ui.components.VaultFieldKind
import com.derizhy.passwordstorage.ui.components.VaultTextField
import com.derizhy.passwordstorage.ui.components.vaultRadioButtonColors
import com.derizhy.passwordstorage.ui.components.vaultTopAppBarColors
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme

/** [onDone] gets the number of entries written; the caller shows "Imported N passwords". */
@Composable
internal fun ImportRoute(onBack: () -> Unit, onDone: (Int) -> Unit) {
    val container = (LocalContext.current.applicationContext as App).container
    val vm: ImportViewModel = viewModel(factory = ImportViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val currentOnDone by rememberUpdatedState(onDone)
    LaunchedEffect(vm) { vm.done.collect { currentOnDone(it) } }
    ImportScreen(state = state, onEvent = vm::onEvent, onBack = onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun ImportScreen(state: ImportUiState, onEvent: (ImportEvent) -> Unit, onBack: () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.import_title)) },
                navigationIcon = { BackIconButton(onBack) },
                colors = vaultTopAppBarColors(),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.SectionGap),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dimens.SectionGap),
        ) {
            when (state.step) {
                ImportStep.ChooseFile -> ChooseFileStep(state.fileError, onEvent)
                ImportStep.Passphrase -> PassphraseStep(state, onEvent)
                ImportStep.Decrypting -> ProgressStep(stringResource(R.string.import_decrypting))
                ImportStep.Preview -> PreviewStep(state, onEvent)
                ImportStep.Importing -> ProgressStep(stringResource(R.string.import_importing))
            }
        }
    }

    if (state.confirmingReplace) {
        val current = state.counts?.current ?: 0
        ConfirmDialog(
            title = stringResource(R.string.import_replace_title),
            body = pluralStringResource(R.plurals.import_replace_body, current, current, state.importCount),
            confirmText = stringResource(R.string.import_replace_confirm),
            dismissText = stringResource(R.string.action_cancel),
            onConfirm = { onEvent(ImportEvent.ConfirmReplace) },
            onDismiss = { onEvent(ImportEvent.DismissReplace) },
        )
    }
}

@Composable
private fun ChooseFileStep(error: ImportFileError?, onEvent: (ImportEvent) -> Unit) {
    Header(stringResource(R.string.import_choose_title), stringResource(R.string.import_choose_body))
    MessageBox(error?.let { fileErrorText(it) }.orEmpty(), isError = true)
    PrimaryButton(
        text = stringResource(if (error == null) R.string.import_choose_button else R.string.import_choose_another),
        enabled = true,
    ) { onEvent(ImportEvent.ChooseFile) }
}

@Composable
private fun PassphraseStep(state: ImportUiState, onEvent: (ImportEvent) -> Unit) {
    Header(stringResource(R.string.import_passphrase_title), stringResource(R.string.import_passphrase_body))
    VaultTextField(
        label = stringResource(R.string.import_passphrase_label),
        value = state.passphrase,
        onValueChange = { onEvent(ImportEvent.PassphraseChanged(it)) },
        kind = VaultFieldKind.Password,
        imeAction = ImeAction.Done,
        keyboardActions = KeyboardActions(onDone = { onEvent(ImportEvent.Open) }),
    )
    MessageBox(state.message?.let { messageText(it) }.orEmpty(), isError = true)
    PrimaryButton(stringResource(R.string.import_open_button), enabled = state.canOpen) { onEvent(ImportEvent.Open) }
    OutlinedButton(
        onClick = { onEvent(ImportEvent.ChooseFile) },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.MinTouchTarget),
    ) { Text(stringResource(R.string.import_choose_another), color = MaterialTheme.colorScheme.onBackground) }
}

@Composable
private fun PreviewStep(state: ImportUiState, onEvent: (ImportEvent) -> Unit) {
    val counts = state.counts ?: return
    Header(
        title = stringResource(R.string.import_preview_title),
        body = stringResource(
            R.string.import_counts_format,
            pluralStringResource(R.plurals.import_found, counts.found, counts.found),
            pluralStringResource(R.plurals.import_duplicates, counts.duplicates, counts.duplicates),
            pluralStringResource(R.plurals.import_invalid, counts.invalid, counts.invalid),
        ),
    )
    Column(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        ModeOption(
            title = stringResource(R.string.import_mode_merge),
            body = pluralStringResource(R.plurals.import_mode_merge_body, counts.mergeCount, counts.mergeCount),
            selected = state.mode == ImportMode.MERGE,
            onSelect = { onEvent(ImportEvent.ModeSelected(ImportMode.MERGE)) },
        )
        ModeOption(
            title = stringResource(R.string.import_mode_replace),
            body = stringResource(R.string.import_mode_replace_body),
            selected = state.mode == ImportMode.REPLACE,
            onSelect = { onEvent(ImportEvent.ModeSelected(ImportMode.REPLACE)) },
        )
    }
    val message = when {
        state.message != null -> messageText(state.message) to true
        state.importCount == 0 -> stringResource(R.string.import_nothing_to_import) to false
        else -> "" to false
    }
    MessageBox(message.first, isError = message.second)
    PrimaryButton(stringResource(R.string.import_button), enabled = state.canImport) { onEvent(ImportEvent.Import) }
}

/** The whole row selects; TalkBack reads it as one radio button with its label. */
@Composable
private fun ModeOption(title: String, body: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ListRowHeight)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid * 2),
    ) {
        RadioButton(selected = selected, onClick = null, colors = vaultRadioButtonColors())
        Column(verticalArrangement = Arrangement.spacedBy(Dimens.Grid / 2)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ProgressStep(text: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.PinKeySize * 4),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 4),
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.onBackground,
                trackColor = MaterialTheme.colorScheme.outline,
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun Header(title: String, body: String) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.semantics { heading() },
        )
        Text(text = body, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.MinTouchTarget),
    ) { Text(text) }
}

/** Fixed minimum height so the layout does not jump when a message appears. */
@Composable
private fun MessageBox(text: String, isError: Boolean) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.MessageMinHeight)
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun fileErrorText(error: ImportFileError): String = stringResource(
    when (error) {
        ImportFileError.TooLarge -> R.string.import_error_too_large
        ImportFileError.NotAnExport -> R.string.import_error_not_export
        ImportFileError.NewerVersion -> R.string.import_error_newer_version
        ImportFileError.BadKdfParams -> R.string.import_error_bad_params
        ImportFileError.Unreadable -> R.string.import_error_unreadable
    },
)

@Composable
private fun messageText(message: ImportMessage): String = stringResource(
    when (message) {
        ImportMessage.WrongPassphraseOrDamaged -> R.string.import_wrong_passphrase
        ImportMessage.NotAnExport -> R.string.import_error_not_export
        ImportMessage.NotEnoughMemory -> R.string.import_not_enough_memory
        ImportMessage.ImportFailed -> R.string.import_failed
    },
)

// ---- Previews: each step in dark / light / 2x font, plus error states ---------------------------

private val previewCounts = ImportCounts(found = 42, duplicates = 3, invalid = 1, current = 17, mergeCount = 38, replaceCount = 41)

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun ImportChooseFilePreview() {
    PasswordStorageTheme { ImportScreen(ImportUiState(), onEvent = {}, onBack = {}) }
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun ImportFileErrorPreview() {
    PasswordStorageTheme {
        ImportScreen(ImportUiState(fileError = ImportFileError.NewerVersion), onEvent = {}, onBack = {})
    }
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun ImportPassphraseErrorPreview() {
    PasswordStorageTheme {
        ImportScreen(
            ImportUiState(step = ImportStep.Passphrase, passphrase = "wrong", message = ImportMessage.WrongPassphraseOrDamaged),
            onEvent = {},
            onBack = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun ImportDecryptingPreview() {
    PasswordStorageTheme { ImportScreen(ImportUiState(step = ImportStep.Decrypting), onEvent = {}, onBack = {}) }
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun ImportPreviewPreview() {
    PasswordStorageTheme {
        ImportScreen(ImportUiState(step = ImportStep.Preview, counts = previewCounts), onEvent = {}, onBack = {})
    }
}

@PreviewLightDark
@Composable
private fun ImportReplaceConfirmPreview() {
    PasswordStorageTheme {
        ImportScreen(
            ImportUiState(step = ImportStep.Preview, counts = previewCounts, mode = ImportMode.REPLACE, confirmingReplace = true),
            onEvent = {},
            onBack = {},
        )
    }
}
