package com.derizhy.passwordstorage.ui.changepin

import androidx.activity.compose.BackHandler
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
import com.derizhy.passwordstorage.ui.components.PinDots
import com.derizhy.passwordstorage.ui.components.PinPad
import com.derizhy.passwordstorage.ui.components.vaultTopAppBarColors
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme

/** [onDone] runs once after the PIN was changed; [onBack] leaves without changing anything. */
@Composable
internal fun ChangePinRoute(onBack: () -> Unit, onDone: () -> Unit) {
    val container = (LocalContext.current.applicationContext as App).container
    val vm: ChangePinViewModel = viewModel(factory = ChangePinViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val currentOnDone by rememberUpdatedState(onDone)
    LaunchedEffect(vm) { vm.done.collect { currentOnDone() } }

    // Back from "Confirm" returns to "New"; elsewhere Back leaves the screen.
    BackHandler(enabled = state.step == ChangePinStep.Confirm) { vm.onEvent(ChangePinEvent.Back) }

    ChangePinScreen(state = state, onEvent = vm::onEvent, onBack = onBack)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun ChangePinScreen(state: ChangePinUiState, onEvent: (ChangePinEvent) -> Unit, onBack: () -> Unit) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.change_pin_title)) },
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
            if (state.step == ChangePinStep.Saving) {
                SavingStep()
            } else {
                PinStep(state, onEvent)
            }
        }
    }
}

@Composable
private fun PinStep(state: ChangePinUiState, onEvent: (ChangePinEvent) -> Unit) {
    val (title, body) = when (state.step) {
        ChangePinStep.Current -> R.string.change_pin_current_title to null
        ChangePinStep.New -> R.string.change_pin_new_title to R.string.change_pin_new_body
        ChangePinStep.Confirm, ChangePinStep.Saving -> R.string.change_pin_confirm_title to R.string.change_pin_confirm_body
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2),
    ) {
        Text(
            text = stringResource(title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        body?.let {
            Text(
                text = stringResource(it),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
    PinDots(filled = state.filled, shakeKey = state.shakeKey)
    MessageText(state.message)
    PinPad(
        onDigit = { onEvent(ChangePinEvent.Digit(it)) },
        onBackspace = { onEvent(ChangePinEvent.Backspace) },
        enabled = state.inputEnabled && !state.busy,
    )
}

@Composable
private fun SavingStep() {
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
                text = stringResource(R.string.change_pin_saving),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

@Composable
private fun MessageText(message: ChangePinMessage?) {
    val (text, isError) = when (message) {
        null -> "" to false
        is ChangePinMessage.WrongPin -> if (message.attemptsLeft > 0) {
            pluralStringResource(R.plurals.lock_wrong_pin_attempts_left, message.attemptsLeft, message.attemptsLeft) to true
        } else {
            stringResource(R.string.lock_wrong_pin) to true
        }
        is ChangePinMessage.LockedOut -> stringResource(
            R.string.lock_locked_out,
            message.remainingSeconds / 60,
            message.remainingSeconds % 60,
        ) to false
        ChangePinMessage.TooEasy -> stringResource(R.string.pin_error_too_easy) to true
        ChangePinMessage.SameAsCurrent -> stringResource(R.string.change_pin_error_same) to true
        ChangePinMessage.Mismatch -> stringResource(R.string.change_pin_error_mismatch) to true
        ChangePinMessage.Failed -> stringResource(R.string.change_pin_error_failed) to true
        ChangePinMessage.KeystoreFailure -> stringResource(R.string.lock_keystore_failure) to true
    }
    // Fixed minimum height so the pad does not jump when a message appears.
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
private fun ChangePinCurrentPreview() {
    PasswordStorageTheme { ChangePinScreen(ChangePinUiState(filled = 3), onEvent = {}, onBack = {}) }
}

@PreviewLightDark
@Composable
private fun ChangePinTooEasyPreview() {
    PasswordStorageTheme {
        ChangePinScreen(ChangePinUiState(step = ChangePinStep.New, message = ChangePinMessage.TooEasy), onEvent = {}, onBack = {})
    }
}

@PreviewLightDark
@Preview(name = "Locked out, font scale 2.0", fontScale = 2f)
@Composable
private fun ChangePinLockedOutPreview() {
    PasswordStorageTheme {
        ChangePinScreen(
            ChangePinUiState(inputEnabled = false, message = ChangePinMessage.LockedOut(87)),
            onEvent = {},
            onBack = {},
        )
    }
}

@PreviewLightDark
@Composable
private fun ChangePinSavingPreview() {
    PasswordStorageTheme { ChangePinScreen(ChangePinUiState(step = ChangePinStep.Saving), onEvent = {}, onBack = {}) }
}
