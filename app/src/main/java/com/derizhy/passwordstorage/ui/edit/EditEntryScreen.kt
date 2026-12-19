package com.derizhy.passwordstorage.ui.edit

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.derizhy.passwordstorage.App
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.domain.EntryDraft
import com.derizhy.passwordstorage.domain.EntryField
import com.derizhy.passwordstorage.domain.ValidationError
import com.derizhy.passwordstorage.ui.components.BackIconButton
import com.derizhy.passwordstorage.ui.components.ConfirmDialog
import com.derizhy.passwordstorage.ui.components.VaultFieldKind
import com.derizhy.passwordstorage.ui.components.VaultSnackbarHost
import com.derizhy.passwordstorage.ui.components.VaultTextField
import com.derizhy.passwordstorage.ui.components.vaultTopAppBarColors
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme

/** [entryId] == [EditEntryViewModel.NEW_ENTRY_ID] adds a new entry. [onDone] leaves the screen. */
@Composable
internal fun EditEntryRoute(entryId: Long, onDone: () -> Unit) {
    val container = (LocalContext.current.applicationContext as App).container
    val vm: EditEntryViewModel = viewModel(factory = EditEntryViewModel.factory(container, entryId))
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    val saveFailedText = stringResource(R.string.edit_save_failed)
    val currentOnDone by rememberUpdatedState(onDone)
    LaunchedEffect(vm) {
        vm.effects.collect { effect ->
            when (effect) {
                EditEntryEffect.Saved, EditEntryEffect.Close -> currentOnDone()
                EditEntryEffect.SaveFailed -> snackbar.showSnackbar(saveFailedText)
            }
        }
    }
    // System back goes through the same "Discard changes?" check as the top-bar arrow.
    BackHandler { vm.onEvent(EditEntryEvent.BackRequested) }

    EditEntryScreen(state = state, onEvent = vm::onEvent, snackbarHostState = snackbar)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun EditEntryScreen(
    state: EditEntryUiState,
    onEvent: (EditEntryEvent) -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val focusManager = LocalFocusManager.current
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(if (state.isNew) R.string.edit_title_add else R.string.edit_title_edit)) },
                navigationIcon = { BackIconButton { onEvent(EditEntryEvent.BackRequested) } },
                actions = {
                    TextButton(
                        onClick = {
                            focusManager.clearFocus()
                            onEvent(EditEntryEvent.Save)
                        },
                        enabled = state.canSave,
                    ) {
                        Text(
                            text = stringResource(R.string.edit_save),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (state.canSave) {
                                MaterialTheme.colorScheme.onBackground
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                },
                colors = vaultTopAppBarColors(),
            )
        },
        snackbarHost = { VaultSnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        if (state.loading) return@Scaffold
        val errors = state.visibleErrors
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 4),
            verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 5),
        ) {
            Field(EditField.SERVICE, R.string.field_service, state.draft.service, errors[EntryField.SERVICE], onEvent)

            // The "at least one" message shows once, above the three identity fields.
            errors[EntryField.IDENTITY]?.let { error -> GroupError(error) }
            Field(EditField.USERNAME, R.string.field_username, state.draft.username, errors[EntryField.USERNAME], onEvent)
            Field(
                EditField.EMAIL, R.string.field_email, state.draft.email, errors[EntryField.EMAIL], onEvent,
                kind = VaultFieldKind.Email,
            )
            Field(
                EditField.PHONE, R.string.field_phone, state.draft.phone, errors[EntryField.PHONE], onEvent,
                kind = VaultFieldKind.Phone,
            )

            // The "password or PIN" message shows once, above the two secret fields.
            errors[EntryField.SECRET]?.let { error -> GroupError(error) }
            Field(
                EditField.PASSWORD, R.string.field_password, state.draft.password, errors[EntryField.PASSWORD], onEvent,
                kind = VaultFieldKind.Password,
            )
            Field(
                EditField.PIN, R.string.field_pin, state.draft.pin, errors[EntryField.PIN], onEvent,
                kind = VaultFieldKind.Pin,
                imeAction = ImeAction.Done,
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            )
        }
    }

    if (state.showDiscardDialog) {
        ConfirmDialog(
            title = stringResource(R.string.edit_discard_title),
            body = stringResource(R.string.edit_discard_body),
            confirmText = stringResource(R.string.edit_discard_confirm),
            dismissText = stringResource(R.string.edit_keep_editing),
            onConfirm = { onEvent(EditEntryEvent.DiscardConfirmed) },
            onDismiss = { onEvent(EditEntryEvent.DiscardDismissed) },
            // Danger color is reserved for Delete and validation errors (ui-design.md).
            destructive = false,
        )
    }
}

/** A message shared by a group of fields, shown once above them and announced politely. */
@Composable
private fun GroupError(error: ValidationError) {
    Text(
        text = stringResource(error.messageRes()),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
}

@Composable
private fun Field(
    field: EditField,
    @StringRes label: Int,
    value: String,
    error: ValidationError?,
    onEvent: (EditEntryEvent) -> Unit,
    kind: VaultFieldKind = VaultFieldKind.Text,
    imeAction: ImeAction = ImeAction.Next,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    VaultTextField(
        label = stringResource(label),
        value = value,
        onValueChange = { onEvent(EditEntryEvent.Changed(field, it)) },
        kind = kind,
        error = error?.let { stringResource(it.messageRes()) },
        imeAction = imeAction,
        keyboardActions = keyboardActions,
        onFocusLost = { onEvent(EditEntryEvent.FocusLost(field)) },
    )
}

@StringRes
private fun ValidationError.messageRes(): Int = when (this) {
    ValidationError.SERVICE_REQUIRED -> R.string.error_service_required
    ValidationError.SERVICE_TOO_LONG -> R.string.error_max_64
    ValidationError.IDENTITY_REQUIRED -> R.string.error_identity_required
    ValidationError.USERNAME_TOO_LONG -> R.string.error_max_128
    ValidationError.EMAIL_INVALID -> R.string.error_email_invalid
    ValidationError.PHONE_INVALID -> R.string.error_phone_invalid
    ValidationError.SECRET_REQUIRED -> R.string.error_secret_required
    ValidationError.PASSWORD_TOO_LONG -> R.string.error_max_512
    ValidationError.PIN_INVALID -> R.string.error_pin_invalid
}

// ---- Previews: add, edit with errors, discard dialog; dark / light / 2x font ---------------------

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun EditEntryAddPreview() {
    PasswordStorageTheme { EditEntryScreen(EditEntryUiState(isNew = true), onEvent = {}) }
}

@PreviewLightDark
@Preview(name = "Errors, font scale 2.0", fontScale = 2f)
@Composable
private fun EditEntryErrorsPreview() {
    PasswordStorageTheme {
        EditEntryScreen(
            EditEntryUiState(
                isNew = false,
                loading = false,
                draft = EntryDraft(service = "", username = "", email = "someone@", phone = "", password = "secret"),
                visibleErrors = mapOf(
                    EntryField.SERVICE to ValidationError.SERVICE_REQUIRED,
                    EntryField.EMAIL to ValidationError.EMAIL_INVALID,
                ),
            ),
            onEvent = {},
        )
    }
}

@PreviewLightDark
@Preview(name = "Secret errors, font scale 2.0", fontScale = 2f)
@Composable
private fun EditEntrySecretErrorsPreview() {
    PasswordStorageTheme {
        EditEntryScreen(
            EditEntryUiState(
                isNew = true,
                draft = EntryDraft(service = "Bank card", username = "card", email = "", phone = "", password = "", pin = "12"),
                visibleErrors = mapOf(EntryField.PIN to ValidationError.PIN_INVALID),
            ),
            onEvent = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun EditEntrySecretRequiredPreview() {
    PasswordStorageTheme {
        EditEntryScreen(
            EditEntryUiState(
                isNew = true,
                draft = EntryDraft(service = "Bank card", username = "card", email = "", phone = "", password = ""),
                visibleErrors = mapOf(EntryField.SECRET to ValidationError.SECRET_REQUIRED),
            ),
            onEvent = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun EditEntryDiscardPreview() {
    PasswordStorageTheme {
        EditEntryScreen(
            EditEntryUiState(
                isNew = false,
                loading = false,
                draft = EntryDraft(service = "Google", username = "someone", email = "", phone = "", password = "secret"),
                canSave = true,
                showDiscardDialog = true,
            ),
            onEvent = {},
        )
    }
}
