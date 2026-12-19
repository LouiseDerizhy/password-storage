package com.derizhy.passwordstorage.ui.biometric

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.derizhy.passwordstorage.App
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.ui.components.BackIconButton
import com.derizhy.passwordstorage.ui.components.BiometricRequest
import com.derizhy.passwordstorage.ui.components.PinDots
import com.derizhy.passwordstorage.ui.components.PinPad
import com.derizhy.passwordstorage.ui.components.rememberBiometricLauncher
import com.derizhy.passwordstorage.ui.components.vaultTopAppBarColors
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme

/** [onDone] runs once biometric unlock is on; [onBack] leaves without changing anything. */
@Composable
internal fun EnableBiometricRoute(onBack: () -> Unit, onDone: () -> Unit) {
    val container = (LocalContext.current.applicationContext as App).container
    val vm: EnableBiometricViewModel = viewModel(factory = EnableBiometricViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()

    val title = stringResource(R.string.biometric_enroll_title)
    val cancel = stringResource(R.string.biometric_cancel)
    val showPrompt = rememberBiometricLauncher(vm::onBiometricOutcome)
    LaunchedEffect(vm) {
        vm.biometricRequests.collect { cipher -> showPrompt(BiometricRequest(cipher, title, cancel)) }
    }
    val currentOnDone by rememberUpdatedState(onDone)
    LaunchedEffect(vm) { vm.done.collect { currentOnDone() } }

    EnableBiometricScreen(state = state, onEvent = vm::onEvent, onBack = onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun EnableBiometricScreen(
    state: EnableBiometricUiState,
    onEvent: (EnableBiometricEvent) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_biometric_unlock)) },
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
            Header()
            when (state.step) {
                EnableBiometricStep.Pin -> {
                    PinDots(filled = state.filled, shakeKey = state.shakeKey)
                    MessageText(state.message)
                    PinPad(
                        onDigit = { onEvent(EnableBiometricEvent.Digit(it)) },
                        onBackspace = { onEvent(EnableBiometricEvent.Backspace) },
                        enabled = state.inputEnabled && !state.busy,
                    )
                }
                EnableBiometricStep.Enrolling -> EnrollingStep()
            }
        }
    }
}

@Composable
private fun Header() {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2),
    ) {
        Text(
            text = stringResource(R.string.enable_biometric_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = stringResource(R.string.enable_biometric_body),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun EnrollingStep() {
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
                text = stringResource(R.string.enable_biometric_enrolling),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Fixed minimum height so the keypad does not jump when a message appears. */
@Composable
private fun MessageText(message: EnableBiometricMessage?) {
    val (text, isError) = when (message) {
        null -> "" to false
        is EnableBiometricMessage.WrongPin -> if (message.attemptsLeft > 0) {
            pluralStringResource(R.plurals.lock_wrong_pin_attempts_left, message.attemptsLeft, message.attemptsLeft) to true
        } else {
            stringResource(R.string.lock_wrong_pin) to true
        }
        is EnableBiometricMessage.LockedOut -> stringResource(
            R.string.lock_locked_out,
            message.remainingSeconds / 60,
            message.remainingSeconds % 60,
        ) to false
        EnableBiometricMessage.KeystoreFailure -> stringResource(R.string.lock_keystore_failure) to true
        EnableBiometricMessage.Unavailable -> stringResource(R.string.settings_biometric_unavailable) to false
        is EnableBiometricMessage.BiometricError ->
            message.text.ifBlank { stringResource(R.string.settings_biometric_unavailable) } to false
    }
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

// ---- Previews: dark / light / 2x font, wrong PIN, lockout, enrolling -----------------------------

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun EnableBiometricPinPreview() {
    PasswordStorageTheme { EnableBiometricScreen(EnableBiometricUiState(filled = 3), onEvent = {}, onBack = {}) }
}

@PreviewLightDark
@Composable
private fun EnableBiometricWrongPinPreview() {
    PasswordStorageTheme {
        EnableBiometricScreen(
            EnableBiometricUiState(message = EnableBiometricMessage.WrongPin(attemptsLeft = 2)),
            onEvent = {},
            onBack = {},
        )
    }
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun EnableBiometricLockedOutPreview() {
    PasswordStorageTheme {
        EnableBiometricScreen(
            EnableBiometricUiState(inputEnabled = false, message = EnableBiometricMessage.LockedOut(remainingSeconds = 75)),
            onEvent = {},
            onBack = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun EnableBiometricEnrollingPreview() {
    PasswordStorageTheme {
        EnableBiometricScreen(EnableBiometricUiState(step = EnableBiometricStep.Enrolling), onEvent = {}, onBack = {})
    }
}
