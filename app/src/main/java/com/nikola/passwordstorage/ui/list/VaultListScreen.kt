package com.nikola.passwordstorage.ui.list

import androidx.biometric.BiometricManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikola.passwordstorage.App
import com.nikola.passwordstorage.R
import com.nikola.passwordstorage.ui.components.BiometricRequest
import com.nikola.passwordstorage.ui.components.MonogramAvatar
import com.nikola.passwordstorage.ui.components.VaultSnackbarHost
import com.nikola.passwordstorage.ui.components.rememberBiometricLauncher
import com.nikola.passwordstorage.ui.components.vaultTopAppBarColors
import com.nikola.passwordstorage.ui.setup.SetupViewModel
import com.nikola.passwordstorage.ui.theme.Dimens
import com.nikola.passwordstorage.ui.theme.Motion
import com.nikola.passwordstorage.ui.theme.PasswordStorageTheme
import kotlinx.coroutines.launch

/**
 * @param showDeleted true when the detail screen just deleted an entry; the "Deleted" snackbar is
 * shown once, then [onDeletedShown] clears the flag.
 */
@Composable
internal fun VaultListRoute(
    onOpenEntry: (Long) -> Unit,
    onAddEntry: () -> Unit,
    showDeleted: Boolean,
    onDeletedShown: () -> Unit,
) {
    val context = LocalContext.current
    val container = (context.applicationContext as App).container
    val vm: VaultListViewModel = viewModel(
        factory = VaultListViewModel.factory(container) {
            SetupViewModel.strongBiometricsAvailable(BiometricManager.from(context.applicationContext))
        },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    val enrollTitle = stringResource(R.string.biometric_enroll_title)
    val cancel = stringResource(R.string.biometric_cancel)
    val showPrompt = rememberBiometricLauncher(vm::onBiometricOutcome)
    LaunchedEffect(vm) {
        vm.biometricRequests.collect { cipher -> showPrompt(BiometricRequest(cipher, enrollTitle, cancel)) }
    }

    val texts = ListMessageTexts(
        enabled = stringResource(R.string.list_biometric_enabled),
        disabled = stringResource(R.string.list_biometric_disabled),
        unavailable = stringResource(R.string.list_biometric_unavailable),
    )
    LaunchedEffect(vm) {
        vm.messages.collect { message -> snackbar.showSnackbar(texts.of(message)) }
    }

    // Shown from a remembered scope: clearing the flag must not cancel the snackbar.
    val deletedText = stringResource(R.string.list_deleted_snackbar)
    val scope = rememberCoroutineScope()
    val currentOnDeletedShown by rememberUpdatedState(onDeletedShown)
    LaunchedEffect(showDeleted) {
        if (showDeleted) {
            scope.launch { snackbar.showSnackbar(deletedText) }
            currentOnDeletedShown()
        }
    }

    VaultListScreen(
        state = state,
        onEvent = vm::onEvent,
        onOpenEntry = onOpenEntry,
        onAddEntry = onAddEntry,
        snackbarHostState = snackbar,
    )
}

private class ListMessageTexts(val enabled: String, val disabled: String, val unavailable: String) {
    fun of(message: VaultListMessage): String = when (message) {
        VaultListMessage.BiometricEnabled -> enabled
        VaultListMessage.BiometricDisabled -> disabled
        VaultListMessage.BiometricUnavailable -> unavailable
        is VaultListMessage.BiometricError -> message.text.ifBlank { unavailable }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun VaultListScreen(
    state: VaultListUiState,
    onEvent: (VaultListEvent) -> Unit,
    onOpenEntry: (Long) -> Unit,
    onAddEntry: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val listState = rememberLazyListState()
    val fabVisible = listState.fabVisibleOnScroll()

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                colors = vaultTopAppBarColors(),
                actions = { OverflowMenu(state, onEvent) },
            )
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = fabVisible,
                enter = fadeIn(tween(Motion.SHORT_MILLIS, easing = FastOutSlowInEasing)) +
                    scaleIn(tween(Motion.SHORT_MILLIS, easing = FastOutSlowInEasing), initialScale = 0.9f),
                exit = fadeOut(tween(Motion.SHORT_MILLIS, easing = FastOutSlowInEasing)) +
                    scaleOut(tween(Motion.SHORT_MILLIS, easing = FastOutSlowInEasing), targetScale = 0.9f),
            ) {
                FloatingActionButton(
                    onClick = onAddEntry,
                    shape = MaterialTheme.shapes.large,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(painterResource(R.drawable.ic_add_outlined), contentDescription = stringResource(R.string.list_add_entry))
                }
            }
        },
        snackbarHost = { VaultSnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        when {
            state.loading -> Box(Modifier.fillMaxSize().padding(innerPadding))
            state.loadFailed -> CenteredMessage(
                title = stringResource(R.string.list_load_failed),
                body = null,
                modifier = Modifier.padding(innerPadding),
            )
            state.isEmpty -> CenteredMessage(
                title = stringResource(R.string.list_empty_title),
                body = stringResource(R.string.list_empty_body),
                modifier = Modifier.padding(innerPadding),
            )
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding(),
                    // Room for the FAB so the last row is never hidden behind it.
                    bottom = innerPadding.calculateBottomPadding() + Dimens.ListRowHeight + Dimens.FabMargin * 2,
                ),
            ) {
                items(state.rows, key = { it.id }) { row ->
                    EntryRowItem(row = row, onClick = { onOpenEntry(row.id) })
                    HorizontalDivider(
                        modifier = Modifier.padding(start = Dimens.ListDividerInset),
                        thickness = Dimens.Divider,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }
}

@Composable
private fun OverflowMenu(state: VaultListUiState, onEvent: (VaultListEvent) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.ic_more_vert_outlined), contentDescription = stringResource(R.string.list_more_options))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.list_lock_now), style = MaterialTheme.typography.bodyLarge) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_lock_outlined), contentDescription = null) },
                onClick = {
                    expanded = false
                    onEvent(VaultListEvent.LockNow)
                },
            )
            if (state.biometricToggleVisible) {
                val label = stringResource(R.string.list_biometric_unlock)
                DropdownMenuItem(
                    text = { Text(label, style = MaterialTheme.typography.bodyLarge) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_fingerprint_outlined), contentDescription = null) },
                    trailingIcon = {
                        Switch(
                            checked = state.biometricEnabled,
                            onCheckedChange = null, // the whole item toggles
                            colors = vaultSwitchColors(),
                            modifier = Modifier.clearAndSetSemantics { },
                        )
                    },
                    enabled = !state.biometricBusy,
                    onClick = {
                        expanded = false
                        onEvent(VaultListEvent.ToggleBiometric)
                    },
                    modifier = Modifier.semantics {
                        contentDescription = label
                        toggleableState = ToggleableState(state.biometricEnabled)
                    },
                )
            }
        }
    }
}

@Composable
private fun vaultSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    checkedBorderColor = MaterialTheme.colorScheme.primary,
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    uncheckedBorderColor = MaterialTheme.colorScheme.outline,
)

@Composable
private fun EntryRowItem(row: EntryRow, onClick: () -> Unit) {
    val openLabel = stringResource(R.string.list_open_entry, row.service)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ListRowHeight)
            .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onClick)
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid * 4),
    ) {
        MonogramAvatar(row.service)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.Grid / 2)) {
            Text(
                text = row.service,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            row.secondary?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Icon(
            painter = painterResource(R.drawable.ic_chevron_right_outlined),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CenteredMessage(title: String, body: String?, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.SectionGap),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Dimens.Grid * 2, Alignment.CenterVertically),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_lock_outlined),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(Dimens.EmptyStateIconSize),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        body?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/** FAB visibility: hidden while scrolling down, shown again on any scroll up (and initially). */
@Composable
private fun LazyListState.fabVisibleOnScroll(): Boolean {
    var visible by remember(this) { mutableStateOf(true) }
    LaunchedEffect(this) {
        var previous = firstVisibleItemIndex to firstVisibleItemScrollOffset
        snapshotFlow { firstVisibleItemIndex to firstVisibleItemScrollOffset }.collect { current ->
            val (index, offset) = current
            val (prevIndex, prevOffset) = previous
            if (current != previous) visible = index < prevIndex || (index == prevIndex && offset < prevOffset)
            previous = current
        }
    }
    return visible
}

// ---- Previews: list, empty, dark / light / 2x font -----------------------------------------------

private val sampleRows = listOf(
    EntryRow(1, "Facebook", "someone@example.com"),
    EntryRow(2, "Google", "someone"),
    EntryRow(3, "Google", "+62 812 3456 7890"),
    EntryRow(4, "Instagram", "someone.photos"),
)

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun VaultListPreview() {
    PasswordStorageTheme {
        VaultListScreen(
            state = VaultListUiState(loading = false, rows = sampleRows, biometricToggleVisible = true),
            onEvent = {},
            onOpenEntry = {},
            onAddEntry = {},
        )
    }
}

@PreviewLightDark
@Preview(name = "Empty, font scale 2.0", fontScale = 2f)
@Composable
private fun VaultListEmptyPreview() {
    PasswordStorageTheme {
        VaultListScreen(state = VaultListUiState(loading = false), onEvent = {}, onOpenEntry = {}, onAddEntry = {})
    }
}
