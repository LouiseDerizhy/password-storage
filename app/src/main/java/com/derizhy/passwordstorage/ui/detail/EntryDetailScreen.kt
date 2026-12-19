package com.derizhy.passwordstorage.ui.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.derizhy.passwordstorage.App
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.ui.components.BackIconButton
import com.derizhy.passwordstorage.ui.components.ConfirmDialog
import com.derizhy.passwordstorage.ui.components.DetailFieldRow
import com.derizhy.passwordstorage.ui.components.SecretKind
import com.derizhy.passwordstorage.ui.components.VaultSnackbarHost
import com.derizhy.passwordstorage.ui.components.vaultTopAppBarColors
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme

@Composable
internal fun EntryDetailRoute(
    entryId: Long,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onDeleted: () -> Unit,
) {
    val container = (LocalContext.current.applicationContext as App).container
    val vm: EntryDetailViewModel = viewModel(factory = EntryDetailViewModel.factory(container, entryId))
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    val copiedText = stringResource(R.string.copied_snackbar)
    val deleteFailedText = stringResource(R.string.detail_delete_failed)
    // Leaving the screen (to Edit, or the app going to the background) masks password and PIN again.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onEvent(EntryDetailEvent.ScreenHidden) }

    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnDeleted by rememberUpdatedState(onDeleted)
    LaunchedEffect(vm) {
        vm.effects.collect { effect ->
            when (effect) {
                EntryDetailEffect.Copied -> snackbar.showSnackbar(copiedText)
                EntryDetailEffect.DeleteFailed -> snackbar.showSnackbar(deleteFailedText)
                EntryDetailEffect.Deleted -> currentOnDeleted()
                EntryDetailEffect.Gone -> currentOnBack()
            }
        }
    }

    EntryDetailScreen(
        state = state,
        onEvent = vm::onEvent,
        onBack = onBack,
        onEdit = { onEdit(entryId) },
        snackbarHostState = snackbar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun EntryDetailScreen(
    state: EntryDetailUiState,
    onEvent: (EntryDetailEvent) -> Unit,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(state.service, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackIconButton(onBack) },
                actions = {
                    if (!state.loading) {
                        IconButton(onClick = onEdit, enabled = !state.deleting) {
                            Icon(painterResource(R.drawable.ic_edit_outlined), contentDescription = stringResource(R.string.detail_edit))
                        }
                        IconButton(onClick = { onEvent(EntryDetailEvent.DeleteClicked) }, enabled = !state.deleting) {
                            Icon(painterResource(R.drawable.ic_delete_outlined), contentDescription = stringResource(R.string.detail_delete))
                        }
                    }
                },
                colors = vaultTopAppBarColors(),
            )
        },
        snackbarHost = { VaultSnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        if (state.loading) return@Scaffold
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = Dimens.Grid * 2),
        ) {
            // Only filled fields are shown, in order: Username / ID · Email · Phone · Password · PIN.
            state.username?.let {
                DetailFieldRow(stringResource(R.string.field_username), it, { onEvent(EntryDetailEvent.Copy(DetailField.USERNAME)) })
            }
            state.email?.let {
                DetailFieldRow(stringResource(R.string.field_email), it, { onEvent(EntryDetailEvent.Copy(DetailField.EMAIL)) })
            }
            state.phone?.let {
                DetailFieldRow(stringResource(R.string.field_phone), it, { onEvent(EntryDetailEvent.Copy(DetailField.PHONE)) })
            }
            if (state.hasPassword) {
                DetailFieldRow(
                    label = stringResource(R.string.field_password),
                    value = state.revealedPassword.orEmpty(),
                    onCopy = { onEvent(EntryDetailEvent.Copy(DetailField.PASSWORD)) },
                    masked = state.passwordMasked,
                    onToggleReveal = { onEvent(EntryDetailEvent.ToggleReveal) },
                    secret = SecretKind.PASSWORD,
                )
            }
            if (state.hasPin) {
                DetailFieldRow(
                    label = stringResource(R.string.field_pin),
                    value = state.revealedPin.orEmpty(),
                    onCopy = { onEvent(EntryDetailEvent.Copy(DetailField.PIN)) },
                    masked = state.pinMasked,
                    onToggleReveal = { onEvent(EntryDetailEvent.TogglePinReveal) },
                    secret = SecretKind.PIN,
                )
            }
        }
    }

    if (state.showDeleteDialog) {
        ConfirmDialog(
            title = stringResource(R.string.detail_delete_title, state.service),
            body = stringResource(R.string.detail_delete_body),
            confirmText = stringResource(R.string.detail_delete_confirm),
            dismissText = stringResource(R.string.action_cancel),
            onConfirm = { onEvent(EntryDetailEvent.DeleteConfirmed) },
            onDismiss = { onEvent(EntryDetailEvent.DeleteDismissed) },
            destructive = true,
        )
    }
}

// ---- Previews ------------------------------------------------------------------------------------

private val sample = EntryDetailUiState(
    loading = false,
    service = "Google",
    username = "someone",
    email = "someone@example.com",
    hasPassword = true,
)

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun EntryDetailMaskedPreview() {
    PasswordStorageTheme { EntryDetailScreen(sample, onEvent = {}, onBack = {}, onEdit = {}) }
}

@PreviewLightDark
@Composable
private fun EntryDetailRevealedPreview() {
    PasswordStorageTheme {
        EntryDetailScreen(sample.copy(phone = "+628123456789", revealedPassword = " c0rrect-horse "), onEvent = {}, onBack = {}, onEdit = {})
    }
}

@PreviewLightDark
@Preview(name = "PIN only, font scale 2.0", fontScale = 2f)
@Composable
private fun EntryDetailPinOnlyPreview() {
    PasswordStorageTheme {
        EntryDetailScreen(sample.copy(hasPassword = false, hasPin = true), onEvent = {}, onBack = {}, onEdit = {})
    }
}

@PreviewLightDark
@Composable
private fun EntryDetailPasswordAndPinPreview() {
    PasswordStorageTheme {
        EntryDetailScreen(sample.copy(hasPin = true, revealedPin = "0042"), onEvent = {}, onBack = {}, onEdit = {})
    }
}

@PreviewLightDark
@Preview(name = "Delete dialog, font scale 2.0", fontScale = 2f)
@Composable
private fun EntryDetailDeleteDialogPreview() {
    PasswordStorageTheme {
        EntryDetailScreen(sample.copy(showDeleteDialog = true), onEvent = {}, onBack = {}, onEdit = {})
    }
}
