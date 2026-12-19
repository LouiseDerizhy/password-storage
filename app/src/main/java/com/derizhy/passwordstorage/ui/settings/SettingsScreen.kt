package com.derizhy.passwordstorage.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.derizhy.passwordstorage.App
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.domain.AppLanguage
import com.derizhy.passwordstorage.domain.ThemeMode
import com.derizhy.passwordstorage.ui.components.BackIconButton
import com.derizhy.passwordstorage.ui.components.SegmentedChoice
import com.derizhy.passwordstorage.ui.components.VaultSnackbarHost
import com.derizhy.passwordstorage.ui.components.vaultSwitchColors
import com.derizhy.passwordstorage.ui.components.vaultTopAppBarColors
import com.derizhy.passwordstorage.ui.export.ExportOutcomeSnackbar
import com.derizhy.passwordstorage.ui.setup.SetupViewModel
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme
import kotlinx.coroutines.launch

/**
 * @param showPinChanged true when Change PIN just succeeded; "PIN changed" is shown once, then
 * [onPinChangedShown] clears the flag.
 * @param showBiometricEnabled true when the PIN screen just turned biometric unlock on; Settings
 * re-reads its state and announces it once, then [onBiometricEnabledShown] clears the flag.
 */
@Composable
internal fun SettingsRoute(
    onBack: () -> Unit,
    onChangePin: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onEnableBiometric: () -> Unit,
    showPinChanged: Boolean,
    onPinChangedShown: () -> Unit,
    showBiometricEnabled: Boolean,
    onBiometricEnabledShown: () -> Unit,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as App).container
    val vm: SettingsViewModel = viewModel(
        factory = SettingsViewModel.factory(container) {
            SetupViewModel.strongBiometricsAvailable(BiometricManager.from(context.applicationContext))
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    // Turning biometric unlock on needs the app PIN first: that happens on its own screen.
    val currentOnEnableBiometric by rememberUpdatedState(onEnableBiometric)
    LaunchedEffect(vm) { vm.enableRequests.collect { currentOnEnableBiometric() } }
    // Lock now: the vault is already locked; close the app and drop it from recents.
    LaunchedEffect(vm) { vm.closeRequests.collect { context.findActivity()?.finishAndRemoveTask() } }
    // Android 8–12: show the new language (13+ recreates by itself).
    LaunchedEffect(vm) { vm.recreateRequests.collect { context.findActivity()?.recreate() } }
    val currentOnBiometricEnabledShown by rememberUpdatedState(onBiometricEnabledShown)
    LaunchedEffect(showBiometricEnabled) {
        if (showBiometricEnabled) {
            vm.onEvent(SettingsEvent.BiometricEnabledElsewhere)
            currentOnBiometricEnabledShown()
        }
    }

    val texts = SettingsMessageTexts(
        enabled = stringResource(R.string.settings_biometric_enabled),
        disabled = stringResource(R.string.settings_biometric_disabled),
        unavailable = stringResource(R.string.settings_biometric_unavailable),
    )
    LaunchedEffect(vm) {
        vm.messages.collect { message -> snackbar.showSnackbar(texts.of(message)) }
    }

    // Shown from a remembered scope: clearing the flag must not cancel the snackbar.
    val pinChangedText = stringResource(R.string.settings_pin_changed)
    val scope = rememberCoroutineScope()
    val currentOnPinChangedShown by rememberUpdatedState(onPinChangedShown)
    LaunchedEffect(showPinChanged) {
        if (showPinChanged) {
            scope.launch { snackbar.showSnackbar(pinChangedText) }
            currentOnPinChangedShown()
        }
    }

    ExportOutcomeSnackbar(snackbar)

    val versionName = remember(context) {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
    }

    SettingsScreen(
        state = state,
        onEvent = vm::onEvent,
        onBack = onBack,
        onChangePin = onChangePin,
        onExport = onExport,
        onImport = onImport,
        versionName = versionName,
        snackbarHostState = snackbar,
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private class SettingsMessageTexts(val enabled: String, val disabled: String, val unavailable: String) {
    fun of(message: SettingsMessage): String = when (message) {
        SettingsMessage.BiometricEnabled -> enabled
        SettingsMessage.BiometricDisabled -> disabled
        SettingsMessage.BiometricUnavailable -> unavailable
        is SettingsMessage.BiometricError -> message.text.ifBlank { unavailable }
    }
}

/**
 * Sections in order: Appearance (Theme, Language) · Security (v2-features.md §0: Change PIN ·
 * Biometric unlock · Export · Import · Lock now) · Privacy · About.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun SettingsScreen(
    state: SettingsUiState,
    onEvent: (SettingsEvent) -> Unit,
    onBack: () -> Unit,
    onChangePin: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    versionName: String = "",
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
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
                .verticalScroll(rememberScrollState()),
        ) {
            SectionHeader(stringResource(R.string.settings_section_appearance))
            ChoiceItem(
                label = stringResource(R.string.settings_theme),
                supporting = stringResource(R.string.settings_theme_supporting),
            ) {
                SegmentedChoice(
                    options = ThemeMode.entries,
                    selected = state.themeMode,
                    label = { stringResource(it.labelRes()) },
                    onSelect = { onEvent(SettingsEvent.SetTheme(it)) },
                )
            }
            Divider()
            ChoiceItem(
                label = stringResource(R.string.settings_language),
                supporting = stringResource(R.string.settings_language_supporting),
            ) {
                SegmentedChoice(
                    options = AppLanguage.entries,
                    selected = state.language,
                    label = { stringResource(it.labelRes()) },
                    onSelect = { onEvent(SettingsEvent.SetLanguage(it)) },
                )
            }
            SectionHeader(stringResource(R.string.settings_section_security))
            SettingsItem(label = stringResource(R.string.settings_change_pin), onClick = onChangePin, chevron = true)
            if (state.biometricToggleVisible) {
                Divider()
                SwitchItem(
                    label = stringResource(R.string.settings_biometric_unlock),
                    checked = state.biometricEnabled,
                    enabled = !state.biometricBusy,
                    onToggle = { onEvent(SettingsEvent.ToggleBiometric) },
                )
            }
            Divider()
            SettingsItem(label = stringResource(R.string.settings_export), onClick = onExport, chevron = true)
            Divider()
            SettingsItem(label = stringResource(R.string.settings_import), onClick = onImport, chevron = true)
            Divider()
            SettingsItem(label = stringResource(R.string.settings_lock_now), onClick = { onEvent(SettingsEvent.LockNow) })

            SectionHeader(stringResource(R.string.settings_section_privacy))
            Paragraph(stringResource(R.string.settings_privacy_body))

            SectionHeader(stringResource(R.string.settings_section_about))
            About(versionName)
        }
    }
}

/** A row; [onClick] null = not available (secondary text color, which keeps ≥ 4.5:1 contrast). */
@Composable
private fun SettingsItem(label: String, onClick: (() -> Unit)?, supporting: String? = null, chevron: Boolean = false) {
    val enabled = onClick != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ListRowHeight)
            .clickable(enabled = enabled, role = Role.Button) { onClick?.invoke() }
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid * 4),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.Grid / 2)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            supporting?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (chevron) {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right_outlined),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Section title: medium-weight body size, primary text, a heading for TalkBack navigation. */
@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier
            .fillMaxWidth()
            .semantics { heading() }
            .padding(start = Dimens.ScreenPaddingH, end = Dimens.ScreenPaddingH, top = Dimens.SectionGap, bottom = Dimens.Grid * 2),
    )
}

/** Plain secondary text under a section (Privacy). */
@Composable
private fun Paragraph(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 2),
    )
}

/** App name, version, license and author. Text only; secondary gray keeps ≥ 4.5:1 contrast. */
@Composable
private fun About(versionName: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = Dimens.ScreenPaddingH, end = Dimens.ScreenPaddingH, top = Dimens.Grid * 2, bottom = Dimens.SectionGap),
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid),
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (versionName.isNotEmpty()) {
            Text(
                text = stringResource(R.string.settings_about_version, versionName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = stringResource(R.string.settings_about_license),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Dimens.Grid * 2))
        Text(
            text = stringResource(R.string.settings_credit),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}

/** A labelled row with its control underneath (fits narrow phones and 200% font). */
@Composable
private fun ChoiceItem(label: String, supporting: String, control: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 4),
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
        Text(supporting, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(Dimens.Grid * 2))
        control()
    }
}

private fun AppLanguage.labelRes(): Int = when (this) {
    AppLanguage.SYSTEM -> R.string.settings_option_system
    AppLanguage.ENGLISH -> R.string.language_english
    AppLanguage.INDONESIAN -> R.string.language_indonesian
}

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_option_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

/** The whole row toggles; TalkBack reads it as one switch with its label. */
@Composable
private fun SwitchItem(label: String, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ListRowHeight)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch) { onToggle() }
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid * 4),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, colors = vaultSwitchColors())
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = Dimens.ScreenPaddingH),
        thickness = Dimens.Divider,
        color = MaterialTheme.colorScheme.outline,
    )
}

// ---- Previews: dark / light / 2x font ---------------------------------------------------------------

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun SettingsPreview() {
    PasswordStorageTheme {
        SettingsScreen(
            state = SettingsUiState(biometricToggleVisible = true, biometricEnabled = true, themeMode = ThemeMode.LIGHT),
            onEvent = {},
            onBack = {},
            onChangePin = {},
            onExport = {},
            onImport = {},
            versionName = "0.1.5",
        )
    }
}

@PreviewLightDark
@Composable
private fun SettingsNoBiometricsPreview() {
    PasswordStorageTheme {
        SettingsScreen(state = SettingsUiState(), onEvent = {}, onBack = {}, onChangePin = {}, onExport = {}, onImport = {})
    }
}
