package com.derizhy.passwordstorage.ui.list

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.derizhy.passwordstorage.App
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.domain.SortMode
import com.derizhy.passwordstorage.ui.components.MonogramAvatar
import com.derizhy.passwordstorage.ui.components.SearchField
import com.derizhy.passwordstorage.ui.components.VaultSnackbarHost
import com.derizhy.passwordstorage.ui.export.ExportOutcomeSnackbar
import com.derizhy.passwordstorage.ui.components.vaultTopAppBarColors
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.Motion
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme
import kotlinx.coroutines.launch
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/**
 * @param showDeleted true when the detail screen just deleted an entry; the "Deleted" snackbar is
 * shown once, then [onDeletedShown] clears the flag.
 * @param importedCount set when an import just wrote that many entries; "Imported N passwords" is
 * shown once, then [onImportedShown] clears it.
 */
@Composable
internal fun VaultListRoute(
    onOpenEntry: (Long) -> Unit,
    onAddEntry: () -> Unit,
    onOpenSettings: () -> Unit,
    showDeleted: Boolean,
    onDeletedShown: () -> Unit,
    importedCount: Int?,
    onImportedShown: () -> Unit,
) {
    val container = (LocalContext.current.applicationContext as App).container
    val vm: VaultListViewModel = viewModel(factory = VaultListViewModel.factory(container))
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    val reorderFailed = stringResource(R.string.list_reorder_failed)
    LaunchedEffect(vm) {
        vm.messages.collect { message ->
            when (message) {
                VaultListMessage.ReorderFailed -> snackbar.showSnackbar(reorderFailed)
            }
        }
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

    val resources = LocalResources.current
    val currentOnImportedShown by rememberUpdatedState(onImportedShown)
    LaunchedEffect(importedCount) {
        if (importedCount != null) {
            val text = resources.getQuantityString(R.plurals.import_done, importedCount, importedCount)
            scope.launch { snackbar.showSnackbar(text) }
            currentOnImportedShown()
        }
    }

    ExportOutcomeSnackbar(snackbar)

    VaultListScreen(
        state = state,
        onEvent = vm::onEvent,
        onOpenEntry = onOpenEntry,
        onAddEntry = onAddEntry,
        onOpenSettings = onOpenSettings,
        snackbarHostState = snackbar,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun VaultListScreen(
    state: VaultListUiState,
    onEvent: (VaultListEvent) -> Unit,
    onOpenEntry: (Long) -> Unit,
    onAddEntry: () -> Unit,
    onOpenSettings: () -> Unit,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
) {
    val listState = rememberLazyListState()
    val fabVisible = listState.fabVisibleOnScroll()
    // Moves only the in-memory rows; the ViewModel writes once on drop.
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromId = from.key as? Long
        val toId = to.key as? Long
        if (fromId != null && toId != null) onEvent(VaultListEvent.Move(fromId, toId))
    }
    val view = LocalView.current

    // Back while searching closes search first; it never leaves the app from here.
    BackHandler(enabled = state.searchActive) { onEvent(VaultListEvent.CloseSearch) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                if (state.searchActive) {
                    TopAppBar(
                        navigationIcon = {
                            IconButton(onClick = { onEvent(VaultListEvent.CloseSearch) }) {
                                Icon(
                                    painterResource(R.drawable.ic_arrow_back_outlined),
                                    contentDescription = stringResource(R.string.search_close),
                                )
                            }
                        },
                        title = {
                            SearchField(
                                query = state.query,
                                onQueryChange = { onEvent(VaultListEvent.QueryChanged(it)) },
                                modifier = Modifier.fillMaxWidth(),
                                // Coming back from an entry with a query: don't pop the keyboard up again.
                                requestFocus = state.query.isEmpty(),
                            )
                        },
                        colors = vaultTopAppBarColors(),
                        actions = {
                            SortMenu(state.sortMode) { onEvent(VaultListEvent.SelectSort(it)) }
                        },
                    )
                    if (state.showClearToReorder) {
                        Text(
                            text = stringResource(R.string.search_clear_to_reorder),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid),
                        )
                    }
                } else {
                    TopAppBar(
                        title = { Text(stringResource(R.string.app_name)) },
                        colors = vaultTopAppBarColors(),
                        actions = {
                            IconButton(onClick = { onEvent(VaultListEvent.OpenSearch) }) {
                                Icon(painterResource(R.drawable.ic_search_outlined), contentDescription = stringResource(R.string.list_search))
                            }
                            SortMenu(state.sortMode) { onEvent(VaultListEvent.SelectSort(it)) }
                            OverflowMenu(onOpenSettings)
                        },
                    )
                }
            }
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
            state.noResults -> NoResults(state.appliedQuery.trim(), Modifier.padding(innerPadding))
            else -> LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding(),
                    // Room for the FAB so the last row is never hidden behind it.
                    bottom = innerPadding.calculateBottomPadding() + Dimens.ListRowHeight + Dimens.FabMargin * 2,
                ),
            ) {
                itemsIndexed(state.rows, key = { _, row -> row.id }) { index, row ->
                    ReorderableItem(reorderState, key = row.id, enabled = state.reorderable) { dragging ->
                        val handle: (@Composable () -> Unit)? = if (state.reorderable) {
                            {
                                DragHandle(
                                    Modifier.draggableHandle(
                                        onDragStarted = {
                                            view.dragHaptic(start = true)
                                            onEvent(VaultListEvent.DragStarted)
                                        },
                                        onDragStopped = {
                                            view.dragHaptic(start = false)
                                            onEvent(VaultListEvent.DragEnded)
                                        },
                                    ),
                                )
                            }
                        } else {
                            null
                        }
                        Column {
                            EntryRowItem(
                                row = row,
                                onClick = { onOpenEntry(row.id) },
                                dragging = dragging,
                                dragHandle = handle,
                                onMoveUp = if (state.reorderable && index > 0) {
                                    { onEvent(VaultListEvent.MoveUp(row.id)) }
                                } else {
                                    null
                                },
                                onMoveDown = if (state.reorderable && index < state.rows.lastIndex) {
                                    { onEvent(VaultListEvent.MoveDown(row.id)) }
                                } else {
                                    null
                                },
                            )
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
    }
}

/** v2-features.md §2: A → Z, Z → A, Custom order; the active one has a checkmark. */
@Composable
private fun SortMenu(current: SortMode, onSelect: (SortMode) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(painterResource(R.drawable.ic_sort_outlined), contentDescription = stringResource(R.string.list_sort))
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.medium,
        ) {
            SortMode.entries.forEach { mode ->
                val (label, spoken) = when (mode) {
                    SortMode.ALPHA_ASC -> R.string.sort_alpha_asc to R.string.sort_alpha_asc_spoken
                    SortMode.ALPHA_DESC -> R.string.sort_alpha_desc to R.string.sort_alpha_desc_spoken
                    SortMode.CUSTOM -> R.string.sort_custom to R.string.sort_custom
                }
                val spokenText = stringResource(spoken)
                val active = mode == current
                DropdownMenuItem(
                    text = { Text(stringResource(label), style = MaterialTheme.typography.bodyLarge) },
                    trailingIcon = if (active) {
                        { Icon(painterResource(R.drawable.ic_check_outlined), contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelect(mode)
                    },
                    // TalkBack says "A to Z", not "A right arrow Z", and announces the active one as selected.
                    modifier = Modifier.semantics {
                        contentDescription = spokenText
                        selected = active
                    },
                )
            }
        }
    }
}

/** Overflow menu: Settings only (Lock now and the biometric toggle live in Settings, v2 §0). */
@Composable
private fun OverflowMenu(onOpenSettings: () -> Unit) {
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
                text = { Text(stringResource(R.string.list_settings), style = MaterialTheme.typography.bodyLarge) },
                onClick = {
                    expanded = false
                    onOpenSettings()
                },
            )
        }
    }
}

/**
 * One row. In Custom mode [dragHandle] is set: a drag handle replaces the chevron and the row
 * gets "Move up" / "Move down" accessibility actions (null when at an end). The dragged row is
 * lifted with surfaceHigh, a 1dp outline and a 1.02 scale.
 */
@Composable
private fun EntryRowItem(
    row: EntryRow,
    onClick: () -> Unit,
    dragging: Boolean = false,
    dragHandle: (@Composable () -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
) {
    val openLabel = stringResource(R.string.list_open_entry, row.service)
    val moveUpLabel = stringResource(R.string.list_move_up)
    val moveDownLabel = stringResource(R.string.list_move_down)
    val scale by animateFloatAsState(
        targetValue = if (dragging) DRAG_SCALE else 1f,
        animationSpec = tween(Motion.DRAG_LIFT_MILLIS, easing = FastOutSlowInEasing),
        label = "dragScale",
    )
    val shape = MaterialTheme.shapes.medium
    val lifted = if (dragging) {
        Modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
            .border(Dimens.Divider, MaterialTheme.colorScheme.outline, shape)
    } else {
        Modifier.background(MaterialTheme.colorScheme.background)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(lifted)
            .heightIn(min = Dimens.ListRowHeight)
            .semantics {
                val actions = listOfNotNull(
                    onMoveUp?.let { CustomAccessibilityAction(moveUpLabel) { it(); true } },
                    onMoveDown?.let { CustomAccessibilityAction(moveDownLabel) { it(); true } },
                )
                if (actions.isNotEmpty()) customActions = actions
            }
            .clickable(onClickLabel = openLabel, role = Role.Button, onClick = onClick)
            .padding(start = Dimens.ScreenPaddingH, end = if (dragHandle != null) Dimens.Grid else Dimens.ScreenPaddingH)
            .padding(vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid * 4),
    ) {
        MonogramAvatar(row.service)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.Grid / 2)) {
            Text(
                text = row.service.withHighlight(row.highlight),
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
        if (dragHandle != null) {
            dragHandle()
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right_outlined),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 48dp touch target. Not announced: TalkBack users reorder with the row's actions instead. */
@Composable
private fun DragHandle(modifier: Modifier = Modifier) {
    Box(modifier = modifier.size(Dimens.MinTouchTarget), contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(R.drawable.ic_drag_indicator_outlined),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val DRAG_SCALE = 1.02f

/** GESTURE_START / GESTURE_END on API 30+; the closest older constants below that. */
private fun View.dragHaptic(start: Boolean) {
    val constant = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ->
            if (start) HapticFeedbackConstants.GESTURE_START else HapticFeedbackConstants.GESTURE_END
        start -> HapticFeedbackConstants.LONG_PRESS
        else -> HapticFeedbackConstants.CLOCK_TICK
    }
    performHapticFeedback(constant)
}

/** The matched part in SemiBold; no color (monochrome). Out-of-range highlights are ignored. */
private fun String.withHighlight(range: IntRange?): AnnotatedString {
    if (range == null || range.isEmpty() || range.first < 0 || range.last >= length) return AnnotatedString(this)
    return buildAnnotatedString {
        append(this@withHighlight)
        addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), range.first, range.last + 1)
    }
}

/** `No results for "<query>"`, a centered caption. */
@Composable
private fun NoResults(query: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = Dimens.ScreenPaddingH),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.search_no_results, query),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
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
            state = VaultListUiState(loading = false, rows = sampleRows, totalCount = sampleRows.size),
            onEvent = {},
            onOpenEntry = {},
            onAddEntry = {},
            onOpenSettings = {},
        )
    }
}

@PreviewLightDark
@Preview(name = "Empty, font scale 2.0", fontScale = 2f)
@Composable
private fun VaultListEmptyPreview() {
    PasswordStorageTheme {
        VaultListScreen(state = VaultListUiState(loading = false), onEvent = {}, onOpenEntry = {}, onAddEntry = {}, onOpenSettings = {})
    }
}

@PreviewLightDark
@Preview(name = "Custom order, font scale 2.0", fontScale = 2f)
@Composable
private fun VaultListCustomPreview() {
    PasswordStorageTheme {
        VaultListScreen(
            state = VaultListUiState(loading = false, rows = sampleRows, sortMode = SortMode.CUSTOM, totalCount = sampleRows.size),
            onEvent = {},
            onOpenEntry = {},
            onAddEntry = {},
            onOpenSettings = {},
        )
    }
}

@PreviewLightDark
@Preview(name = "Searching, font scale 2.0", fontScale = 2f)
@Composable
private fun VaultListSearchPreview() {
    PasswordStorageTheme {
        VaultListScreen(
            state = VaultListUiState(
                loading = false,
                rows = listOf(sampleRows[1].copy(highlight = 0 until 3), sampleRows[2].copy(highlight = 0 until 3)),
                totalCount = sampleRows.size,
                searchActive = true,
                query = "goo",
                appliedQuery = "goo",
            ),
            onEvent = {},
            onOpenEntry = {},
            onAddEntry = {},
            onOpenSettings = {},
        )
    }
}

@PreviewLightDark
@Preview(name = "Search in Custom order, font scale 2.0", fontScale = 2f)
@Composable
private fun VaultListSearchCustomPreview() {
    PasswordStorageTheme {
        VaultListScreen(
            state = VaultListUiState(
                loading = false,
                rows = listOf(sampleRows[3].copy(highlight = 5 until 9)),
                sortMode = SortMode.CUSTOM,
                totalCount = sampleRows.size,
                searchActive = true,
                query = "gram",
                appliedQuery = "gram",
            ),
            onEvent = {},
            onOpenEntry = {},
            onAddEntry = {},
            onOpenSettings = {},
        )
    }
}

@PreviewLightDark
@Preview(name = "No results, font scale 2.0", fontScale = 2f)
@Composable
private fun VaultListNoResultsPreview() {
    PasswordStorageTheme {
        VaultListScreen(
            state = VaultListUiState(
                loading = false,
                totalCount = sampleRows.size,
                searchActive = true,
                query = "zzz",
                appliedQuery = "zzz",
            ),
            onEvent = {},
            onOpenEntry = {},
            onAddEntry = {},
            onOpenSettings = {},
        )
    }
}

@PreviewLightDark
@Preview(name = "Dragged row, font scale 2.0", fontScale = 2f)
@Composable
private fun DraggedRowPreview() {
    PasswordStorageTheme {
        Column(Modifier.background(MaterialTheme.colorScheme.background).padding(vertical = Dimens.Grid * 4)) {
            EntryRowItem(row = sampleRows[1], onClick = {}, dragging = true, dragHandle = { DragHandle() })
            EntryRowItem(row = sampleRows[2], onClick = {}, dragHandle = { DragHandle() })
        }
    }
}

@PreviewLightDark
@Composable
private fun SortMenuPreview() {
    PasswordStorageTheme {
        Box(Modifier.background(MaterialTheme.colorScheme.background).padding(Dimens.Grid * 4)) {
            SortMenu(current = SortMode.CUSTOM, onSelect = {})
        }
    }
}
