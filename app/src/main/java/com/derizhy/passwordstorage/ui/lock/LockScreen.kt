package com.derizhy.passwordstorage.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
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

/** Collects [LockViewModel] and shows BiometricPrompt when the ViewModel asks for it. */
@Composable
internal fun LockRoute() {
    val container = (LocalContext.current.applicationContext as App).container
    val vm: LockViewModel = viewModel(factory = LockViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()

    val title = stringResource(R.string.biometric_unlock_title)
    val negative = stringResource(R.string.biometric_use_pin)
    val showPrompt = rememberBiometricLauncher(vm::onBiometricOutcome)
    LaunchedEffect(vm) {
        vm.biometricRequests.collect { cipher -> showPrompt(BiometricRequest(cipher, title, negative)) }
    }

    LockScreen(state = state, onEvent = vm::onEvent)
}

@Composable
public fun LockScreen(state: LockUiState, onEvent: (LockEvent) -> Unit) {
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
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.lock_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            PinDots(filled = state.filled, shakeKey = state.shakeKey)
            LockMessageText(state.message)
            PinPad(
                onDigit = { onEvent(LockEvent.Digit(it)) },
                onBackspace = { onEvent(LockEvent.Backspace) },
                enabled = state.inputEnabled,
                onBiometric = if (state.biometricAvailable) {
                    { onEvent(LockEvent.BiometricClicked) }
                } else {
                    null
                },
                biometricEnabled = state.message != LockMessage.KeystoreFailure,
            )
        }
    }
}

@Composable
private fun LockMessageText(message: LockMessage?) {
    val (text, isError) = when (message) {
        null -> "" to false
        is LockMessage.WrongPin -> if (message.attemptsLeft > 0) {
            pluralStringResource(R.plurals.lock_wrong_pin_attempts_left, message.attemptsLeft, message.attemptsLeft) to true
        } else {
            stringResource(R.string.lock_wrong_pin) to true
        }
        is LockMessage.LockedOut -> stringResource(
            R.string.lock_locked_out,
            message.remainingSeconds / 60,
            message.remainingSeconds % 60,
        ) to false
        LockMessage.KeystoreFailure -> stringResource(R.string.lock_keystore_failure) to true
        LockMessage.BiometricInvalidated -> stringResource(R.string.lock_biometric_invalidated) to false
        is LockMessage.BiometricError -> message.text to false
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

// ---- Previews: dark / light / 2x font, plus each message state --------------------------------------

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun LockScreenPreview() {
    PasswordStorageTheme {
        LockScreen(LockUiState(filled = 3, biometricAvailable = true), onEvent = {})
    }
}

@PreviewLightDark
@Composable
private fun LockScreenWrongPinPreview() {
    PasswordStorageTheme {
        LockScreen(LockUiState(message = LockMessage.WrongPin(attemptsLeft = 2)), onEvent = {})
    }
}

@PreviewLightDark
@Preview(name = "Locked out, font scale 2.0", fontScale = 2f)
@Composable
private fun LockScreenLockedOutPreview() {
    PasswordStorageTheme {
        LockScreen(LockUiState(inputEnabled = false, message = LockMessage.LockedOut(87)), onEvent = {})
    }
}

@Preview(name = "Keystore failure")
@Composable
private fun LockScreenKeystoreFailurePreview() {
    PasswordStorageTheme(darkTheme = true) {
        LockScreen(LockUiState(inputEnabled = false, message = LockMessage.KeystoreFailure), onEvent = {})
    }
}
