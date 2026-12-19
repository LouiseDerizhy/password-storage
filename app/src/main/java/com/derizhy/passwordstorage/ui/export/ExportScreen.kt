package com.derizhy.passwordstorage.ui.export

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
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
import com.derizhy.passwordstorage.ui.components.BackIconButton
import com.derizhy.passwordstorage.ui.components.BiometricRequest
import com.derizhy.passwordstorage.ui.components.DetailFieldRow
import com.derizhy.passwordstorage.ui.components.PinDots
import com.derizhy.passwordstorage.ui.components.PinPad
import com.derizhy.passwordstorage.ui.components.VaultFieldKind
import com.derizhy.passwordstorage.ui.components.VaultSnackbarHost
import com.derizhy.passwordstorage.ui.components.VaultTextField
import com.derizhy.passwordstorage.ui.components.rememberBiometricLauncher
import com.derizhy.passwordstorage.ui.components.vaultTopAppBarColors
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme
import kotlinx.coroutines.launch

/** [onDone] runs when the file was written (or failed) while this screen is still open. */
@Composable
internal fun ExportRoute(onBack: () -> Unit, onDone: () -> Unit) {
    val container = (LocalContext.current.applicationContext as App).container
    val vm: ExportViewModel = viewModel(factory = ExportViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val title = stringResource(R.string.biometric_export_title)
    val negative = stringResource(R.string.biometric_use_pin)
    val showPrompt = rememberBiometricLauncher(vm::onBiometricOutcome)
    LaunchedEffect(vm) {
        vm.biometricRequests.collect { cipher -> showPrompt(BiometricRequest(cipher, title, negative)) }
    }
    val currentOnDone by rememberUpdatedState(onDone)
    LaunchedEffect(vm) { vm.done.collect { currentOnDone() } }

    val copiedText = stringResource(R.string.copied_snackbar)
    ExportScreen(
        state = state,
        onEvent = { event ->
            vm.onEvent(event)
            if (event == ExportEvent.CopyGenerated) scope.launch { snackbar.showSnackbar(copiedText) }
        },
        onBack = onBack,
        snackbarHostState = snackbar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun ExportScreen(
    state: ExportUiState,
    onEvent: (ExportEvent) -> Unit,
    onBack: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.export_title)) },
                navigationIcon = { BackIconButton(onBack) },
                colors = vaultTopAppBarColors(),
            )
        },
        snackbarHost = { VaultSnackbarHost(snackbarHostState) },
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
                ExportStep.ReAuth -> ReAuthStep(state, onEvent)
                ExportStep.Warning -> WarningStep(onEvent)
                ExportStep.Passphrase -> PassphraseStep(state, onEvent)
                ExportStep.Encrypting -> ProgressStep(stringResource(R.string.export_encrypting), spinner = true)
                ExportStep.Saving -> ProgressStep(stringResource(R.string.export_saving), spinner = false)
            }
        }
    }
}

@Composable
private fun ReAuthStep(state: ExportUiState, onEvent: (ExportEvent) -> Unit) {
    Header(stringResource(R.string.export_reauth_title), stringResource(R.string.export_reauth_body), centered = true)
    PinDots(filled = state.filled, shakeKey = state.shakeKey)
    AuthMessageText(state.authMessage)
    PinPad(
        onDigit = { onEvent(ExportEvent.Digit(it)) },
        onBackspace = { onEvent(ExportEvent.Backspace) },
        enabled = state.inputEnabled && !state.busy,
        onBiometric = if (state.biometricAvailable) {
            { onEvent(ExportEvent.BiometricClicked) }
        } else {
            null
        },
        biometricEnabled = state.authMessage != ExportAuthMessage.KeystoreFailure,
    )
}

@Composable
private fun WarningStep(onEvent: (ExportEvent) -> Unit) {
    Header(stringResource(R.string.export_warning_title), stringResource(R.string.export_warning_body))
    BodyText(stringResource(R.string.export_warning_lock_note))
    PrimaryButton(stringResource(R.string.export_continue), enabled = true) { onEvent(ExportEvent.ContinueFromWarning) }
}

@Composable
private fun PassphraseStep(state: ExportUiState, onEvent: (ExportEvent) -> Unit) {
    // Errors appear once the user has left a field (or for the confirmation, once it is as long as
    // the passphrase), not while typing for the first time (data-and-validation.md).
    var passphraseLeft by rememberSaveable { mutableStateOf(false) }
    Header(stringResource(R.string.export_passphrase_title), stringResource(R.string.export_passphrase_body))
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 4),
    ) {
        VaultTextField(
            label = stringResource(R.string.export_passphrase_label),
            value = state.passphrase,
            onValueChange = { onEvent(ExportEvent.PassphraseChanged(it)) },
            kind = VaultFieldKind.Password,
            error = if (passphraseLeft && state.passphrase.isNotEmpty() && state.tooShort) {
                stringResource(R.string.export_passphrase_too_short)
            } else {
                null
            },
            onFocusLost = { passphraseLeft = true },
        )
        VaultTextField(
            label = stringResource(R.string.export_confirm_label),
            value = state.confirm,
            onValueChange = { onEvent(ExportEvent.ConfirmChanged(it)) },
            kind = VaultFieldKind.Password,
            error = if (state.mismatch && state.confirm.length >= state.passphrase.length) {
                stringResource(R.string.export_passphrase_mismatch)
            } else {
                null
            },
            imeAction = ImeAction.Done,
            keyboardActions = KeyboardActions(onDone = { onEvent(ExportEvent.Export) }),
        )
        OutlinedButton(
            onClick = { onEvent(ExportEvent.Generate) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Dimens.MinTouchTarget),
        ) { Text(stringResource(R.string.export_generate), color = MaterialTheme.colorScheme.onBackground) }
        if (state.generated) {
            Column(verticalArrangement = Arrangement.spacedBy(Dimens.Grid)) {
                var revealed by remember { mutableStateOf(true) }
                DetailFieldRow(
                    label = stringResource(R.string.export_generated_label),
                    value = state.passphrase,
                    onCopy = { onEvent(ExportEvent.CopyGenerated) },
                    masked = !revealed,
                    onToggleReveal = { revealed = !revealed },
                )
                Text(
                    text = stringResource(R.string.export_generated_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    ExportMessageText(state.message)
    PrimaryButton(stringResource(R.string.export_button), enabled = state.canExport) { onEvent(ExportEvent.Export) }
}

@Composable
private fun ProgressStep(text: String, spinner: Boolean) {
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
            if (spinner) {
                CircularProgressIndicator(
                    color = MaterialTheme.colorScheme.onBackground,
                    trackColor = MaterialTheme.colorScheme.outline,
                )
            }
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
private fun Header(title: String, body: String, centered: Boolean = false) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start,
        )
    }
}

@Composable
private fun BodyText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.fillMaxWidth(),
    )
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

@Composable
private fun AuthMessageText(message: ExportAuthMessage?) {
    val (text, isError) = when (message) {
        null -> "" to false
        is ExportAuthMessage.WrongPin -> if (message.attemptsLeft > 0) {
            pluralStringResource(R.plurals.lock_wrong_pin_attempts_left, message.attemptsLeft, message.attemptsLeft) to true
        } else {
            stringResource(R.string.lock_wrong_pin) to true
        }
        is ExportAuthMessage.LockedOut -> stringResource(
            R.string.lock_locked_out,
            message.remainingSeconds / 60,
            message.remainingSeconds % 60,
        ) to false
        ExportAuthMessage.KeystoreFailure -> stringResource(R.string.lock_keystore_failure) to true
        ExportAuthMessage.BiometricFailed -> stringResource(R.string.export_biometric_failed) to false
        ExportAuthMessage.BiometricInvalidated -> stringResource(R.string.lock_biometric_invalidated) to false
        is ExportAuthMessage.BiometricError -> message.text to false
    }
    MessageBox(text, isError)
}

@Composable
private fun ExportMessageText(message: ExportMessage?) {
    val text = when (message) {
        null -> ""
        ExportMessage.NotEnoughMemory -> stringResource(R.string.export_not_enough_memory)
        ExportMessage.Failed -> stringResource(R.string.export_failed)
    }
    MessageBox(text, isError = true)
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
            color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
    }
}

// ---- Previews: each step in dark / light / 2x font ------------------------------------------------

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun ExportReAuthPreview() {
    PasswordStorageTheme {
        ExportScreen(ExportUiState(filled = 2, biometricAvailable = true), onEvent = {}, onBack = {})
    }
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun ExportWarningPreview() {
    PasswordStorageTheme { ExportScreen(ExportUiState(step = ExportStep.Warning), onEvent = {}, onBack = {}) }
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun ExportGeneratedPreview() {
    val generated = "7K3M-Q9TV-0ABX-RJ4P-ZW8N"
    PasswordStorageTheme {
        ExportScreen(
            ExportUiState(step = ExportStep.Passphrase, passphrase = generated, confirm = generated, generated = true),
            onEvent = {},
            onBack = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun ExportMemoryErrorPreview() {
    PasswordStorageTheme {
        ExportScreen(
            ExportUiState(step = ExportStep.Passphrase, message = ExportMessage.NotEnoughMemory),
            onEvent = {},
            onBack = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun ExportEncryptingPreview() {
    PasswordStorageTheme { ExportScreen(ExportUiState(step = ExportStep.Encrypting), onEvent = {}, onBack = {}) }
}
