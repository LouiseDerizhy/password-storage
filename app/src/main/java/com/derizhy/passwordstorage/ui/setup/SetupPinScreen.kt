package com.derizhy.passwordstorage.ui.setup

import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import com.derizhy.passwordstorage.ui.components.BiometricRequest
import com.derizhy.passwordstorage.ui.components.PinDots
import com.derizhy.passwordstorage.ui.components.PinPad
import com.derizhy.passwordstorage.ui.components.rememberBiometricLauncher
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme

@Composable
internal fun SetupPinRoute(onFinished: () -> Unit) {
    val context = LocalContext.current
    val container = (context.applicationContext as App).container
    val vm: SetupViewModel = viewModel(
        factory = SetupViewModel.factory(container) {
            SetupViewModel.strongBiometricsAvailable(BiometricManager.from(context.applicationContext))
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val currentOnFinished by rememberUpdatedState(onFinished)

    val title = stringResource(R.string.biometric_enroll_title)
    val negative = stringResource(R.string.biometric_cancel)
    val showPrompt = rememberBiometricLauncher(vm::onBiometricOutcome)
    LaunchedEffect(vm) {
        vm.biometricRequests.collect { cipher -> showPrompt(BiometricRequest(cipher, title, negative)) }
    }
    LaunchedEffect(vm) { vm.finished.collect { currentOnFinished() } }

    // Back from "Confirm" returns to "Enter"; elsewhere the system default applies.
    BackHandler(enabled = state.step == SetupStep.Confirm) { vm.onEvent(SetupEvent.Back) }

    SetupPinScreen(state = state, onEvent = vm::onEvent)
}

@Composable
public fun SetupPinScreen(state: SetupUiState, onEvent: (SetupEvent) -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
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
                SetupStep.Enter, SetupStep.Confirm -> PinEntryStep(state, onEvent)
                SetupStep.Creating -> CreatingStep()
                SetupStep.BiometricOffer -> BiometricOfferStep(state, onEvent)
            }
        }
    }
}

@Composable
private fun PinEntryStep(state: SetupUiState, onEvent: (SetupEvent) -> Unit) {
    val entering = state.step == SetupStep.Enter
    Header(
        title = stringResource(if (entering) R.string.setup_enter_title else R.string.setup_confirm_title),
        body = stringResource(if (entering) R.string.setup_enter_body else R.string.setup_confirm_body),
    )
    if (entering) UnrecoverableWarning()
    PinDots(filled = state.filled, shakeKey = state.shakeKey)
    MessageText(state.message)
    PinPad(
        onDigit = { onEvent(SetupEvent.Digit(it)) },
        onBackspace = { onEvent(SetupEvent.Backspace) },
        enabled = true,
    )
}

/** security.md §5: state plainly that a forgotten PIN (or a lost phone) means the data is gone. */
@Composable
private fun UnrecoverableWarning() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(Dimens.Divider, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
            .padding(Dimens.Grid * 4),
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid),
    ) {
        Text(
            text = stringResource(R.string.setup_warning_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = stringResource(R.string.setup_warning_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
private fun CreatingStep() {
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
                text = stringResource(R.string.setup_creating),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun BiometricOfferStep(state: SetupUiState, onEvent: (SetupEvent) -> Unit) {
    Header(
        title = stringResource(R.string.setup_biometric_title),
        body = stringResource(R.string.setup_biometric_body),
    )
    MessageText(state.message)
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2),
    ) {
        Button(
            onClick = { onEvent(SetupEvent.EnableBiometric) },
            enabled = !state.biometricBusy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Dimens.MinTouchTarget),
        ) { Text(stringResource(R.string.setup_biometric_enable)) }
        TextButton(
            onClick = { onEvent(SetupEvent.SkipBiometric) },
            enabled = !state.biometricBusy,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = Dimens.MinTouchTarget),
        ) {
            Text(stringResource(R.string.setup_biometric_skip), color = MaterialTheme.colorScheme.onBackground)
        }
    }
}

@Composable
private fun Header(title: String, body: String) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MessageText(message: SetupMessage?) {
    val (text, isError) = when (message) {
        null -> "" to false
        SetupMessage.Mismatch -> stringResource(R.string.setup_error_mismatch) to true
        SetupMessage.TooEasy -> stringResource(R.string.pin_error_too_easy) to true
        SetupMessage.CreateFailed -> stringResource(R.string.setup_error_create_failed) to true
        SetupMessage.BiometricUnavailable -> stringResource(R.string.setup_biometric_unavailable) to false
        is SetupMessage.BiometricError -> message.text to false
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

// ---- Previews: every step in dark / light / 2x font ----------------------------------------------

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun SetupEnterPreview() {
    PasswordStorageTheme { SetupPinScreen(SetupUiState(filled = 2), onEvent = {}) }
}

@PreviewLightDark
@Composable
private fun SetupConfirmMismatchPreview() {
    PasswordStorageTheme {
        SetupPinScreen(SetupUiState(step = SetupStep.Enter, message = SetupMessage.Mismatch), onEvent = {})
    }
}

@PreviewLightDark
@Composable
private fun SetupTooEasyPreview() {
    PasswordStorageTheme { SetupPinScreen(SetupUiState(message = SetupMessage.TooEasy), onEvent = {}) }
}

@PreviewLightDark
@Preview(name = "Confirm, font scale 2.0", fontScale = 2f)
@Composable
private fun SetupConfirmPreview() {
    PasswordStorageTheme { SetupPinScreen(SetupUiState(step = SetupStep.Confirm, filled = 5), onEvent = {}) }
}

@PreviewLightDark
@Composable
private fun SetupCreatingPreview() {
    PasswordStorageTheme { SetupPinScreen(SetupUiState(step = SetupStep.Creating), onEvent = {}) }
}

@PreviewLightDark
@Preview(name = "Biometric offer, font scale 2.0", fontScale = 2f)
@Composable
private fun SetupBiometricOfferPreview() {
    PasswordStorageTheme { SetupPinScreen(SetupUiState(step = SetupStep.BiometricOffer), onEvent = {}) }
}
