package com.derizhy.passwordstorage.ui.navigation

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.derizhy.passwordstorage.App
import com.derizhy.passwordstorage.core.security.LockState
import com.derizhy.passwordstorage.ui.biometric.EnableBiometricRoute
import com.derizhy.passwordstorage.ui.changepin.ChangePinRoute
import com.derizhy.passwordstorage.ui.detail.EntryDetailRoute
import com.derizhy.passwordstorage.ui.edit.EditEntryRoute
import com.derizhy.passwordstorage.ui.edit.EditEntryViewModel
import com.derizhy.passwordstorage.ui.export.ExportRoute
import com.derizhy.passwordstorage.ui.importing.ImportRoute
import com.derizhy.passwordstorage.ui.list.VaultListRoute
import com.derizhy.passwordstorage.ui.lock.LockRoute
import com.derizhy.passwordstorage.ui.settings.SettingsRoute
import com.derizhy.passwordstorage.ui.setup.SetupPinRoute
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.Motion
import kotlinx.coroutines.flow.combine

/**
 * App root. The lock state decides where the user may be (see [guardNavigation]): whenever it
 * changes, the app force-navigates and clears the back stack, so Back can never return to a vault
 * screen after locking.
 */
@Composable
public fun PasswordStorageApp(lockState: LockState) {
    if (lockState == LockState.Loading) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }
    val navController = rememberNavController()
    val startRoute = remember { startRouteFor(lockState) }

    val importHandoff = (LocalContext.current.applicationContext as App).container.importHandoff
    LaunchedEffect(lockState) {
        enforceGuard(navController, lockState)
        if (lockState != LockState.Unlocked) return@LaunchedEffect
        // A file picked for import (the picker usually locks the app): open the import screen on top
        // of whatever vault screen is showing once unlocked. Its ViewModel takes the file.
        combine(importHandoff.pending, navController.currentBackStackEntryFlow) { pending, entry ->
            shouldOpenImport(lockState, entry.destination.route, filePending = pending != null)
        }.collect { open ->
            if (open) navController.navigate(Routes.IMPORT) { launchSingleTop = true }
        }
    }

    val slide = with(LocalDensity.current) { Dimens.ScreenTransitionSlide.roundToPx() }
    val spec = tween<Float>(Motion.SHORT_MILLIS, easing = FastOutSlowInEasing)
    val slideSpec = tween<IntOffset>(Motion.SHORT_MILLIS, easing = FastOutSlowInEasing)
    NavHost(
        navController = navController,
        startDestination = startRoute,
        // ui-design.md: fade + 8dp slide, 150–250 ms, no springs.
        enterTransition = { fadeIn(spec) + slideInHorizontally(slideSpec) { slide } },
        exitTransition = { fadeOut(spec) },
        popEnterTransition = { fadeIn(spec) },
        popExitTransition = { fadeOut(spec) + slideOutHorizontally(slideSpec) { slide } },
    ) {
        composable(Routes.SETUP) {
            SetupPinRoute(
                onFinished = {
                    navController.navigate(Routes.LIST) {
                        popUpTo(navController.graph.id) { inclusive = true }
                        launchSingleTop = true
                    }
                },
            )
        }
        composable(Routes.LOCK) { LockRoute() }
        composable(Routes.LIST) { entry ->
            VaultGuard(lockState) {
                val deleted by entry.savedStateHandle.getStateFlow(KEY_DELETED, false).collectAsStateWithLifecycle()
                val imported by entry.savedStateHandle.getStateFlow(KEY_IMPORTED, NONE_IMPORTED).collectAsStateWithLifecycle()
                VaultListRoute(
                    onOpenEntry = { id -> navController.navigate(Routes.detail(id)) { launchSingleTop = true } },
                    onAddEntry = { navController.navigate(Routes.edit()) { launchSingleTop = true } },
                    onOpenSettings = { navController.navigate(Routes.SETTINGS) { launchSingleTop = true } },
                    showDeleted = deleted,
                    onDeletedShown = { entry.savedStateHandle[KEY_DELETED] = false },
                    importedCount = imported.takeIf { it != NONE_IMPORTED },
                    onImportedShown = { entry.savedStateHandle[KEY_IMPORTED] = NONE_IMPORTED },
                )
            }
        }
        composable(
            Routes.DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) { entry ->
            VaultGuard(lockState) {
                val id = entry.arguments?.getLong("id") ?: return@VaultGuard
                VaultDetailDestination(navController, id)
            }
        }
        composable(
            Routes.EDIT,
            arguments = listOf(
                navArgument("id") { type = NavType.LongType; defaultValue = EditEntryViewModel.NEW_ENTRY_ID },
            ),
        ) { entry ->
            VaultGuard(lockState) {
                val id = entry.arguments?.getLong("id") ?: EditEntryViewModel.NEW_ENTRY_ID
                EditEntryRoute(entryId = id, onDone = { navController.popBackStack() })
            }
        }
        composable(Routes.SETTINGS) { entry ->
            VaultGuard(lockState) {
                val pinChanged by entry.savedStateHandle.getStateFlow(KEY_PIN_CHANGED, false).collectAsStateWithLifecycle()
                val biometricEnabled by entry.savedStateHandle.getStateFlow(KEY_BIOMETRIC_ENABLED, false)
                    .collectAsStateWithLifecycle()
                SettingsRoute(
                    onBack = { navController.popBackStack() },
                    onChangePin = { navController.navigate(Routes.CHANGE_PIN) { launchSingleTop = true } },
                    onExport = { navController.navigate(Routes.EXPORT) { launchSingleTop = true } },
                    onImport = importHandoff::requestPick,
                    onEnableBiometric = { navController.navigate(Routes.ENABLE_BIOMETRIC) { launchSingleTop = true } },
                    showPinChanged = pinChanged,
                    onPinChangedShown = { entry.savedStateHandle[KEY_PIN_CHANGED] = false },
                    showBiometricEnabled = biometricEnabled,
                    onBiometricEnabledShown = { entry.savedStateHandle[KEY_BIOMETRIC_ENABLED] = false },
                )
            }
        }
        composable(Routes.CHANGE_PIN) {
            VaultGuard(lockState) {
                ChangePinRoute(
                    onBack = { navController.popBackStack() },
                    onDone = {
                        // Tell Settings to show "PIN changed", then return to it.
                        navController.getBackStackEntry(Routes.SETTINGS).savedStateHandle[KEY_PIN_CHANGED] = true
                        navController.popBackStack(Routes.SETTINGS, inclusive = false)
                    },
                )
            }
        }
        composable(Routes.EXPORT) {
            VaultGuard(lockState) {
                ExportRoute(
                    onBack = { navController.popBackStack() },
                    // The file was written (or failed): Settings shows the result.
                    onDone = { navController.popBackStack(Routes.SETTINGS, inclusive = false) },
                )
            }
        }
        composable(Routes.ENABLE_BIOMETRIC) {
            VaultGuard(lockState) {
                EnableBiometricRoute(
                    onBack = { navController.popBackStack() },
                    onDone = {
                        // Tell Settings to refresh and show "Biometric unlock turned on", then return to it.
                        navController.getBackStackEntry(Routes.SETTINGS).savedStateHandle[KEY_BIOMETRIC_ENABLED] = true
                        navController.popBackStack(Routes.SETTINGS, inclusive = false)
                    },
                )
            }
        }
        composable(Routes.IMPORT) {
            VaultGuard(lockState) {
                ImportRoute(
                    onBack = { navController.popBackStack() },
                    onDone = { count ->
                        // v2-features.md §4.10: "Imported N passwords" on the list.
                        navController.getBackStackEntry(Routes.LIST).savedStateHandle[KEY_IMPORTED] = count
                        navController.popBackStack(Routes.LIST, inclusive = false)
                    },
                )
            }
        }
    }
}

@Composable
private fun VaultDetailDestination(navController: NavHostController, id: Long) {
    EntryDetailRoute(
        entryId = id,
        onBack = { navController.popBackStack() },
        onEdit = { navController.navigate(Routes.edit(it)) { launchSingleTop = true } },
        onDeleted = {
            // Tell the list to show "Deleted", then return to it.
            navController.getBackStackEntry(Routes.LIST).savedStateHandle[KEY_DELETED] = true
            navController.popBackStack(Routes.LIST, inclusive = false)
        },
    )
}

/** SavedStateHandle key on the LIST entry: an entry was just deleted. */
private const val KEY_DELETED = "deleted"

/** SavedStateHandle key on the LIST entry: how many entries an import just wrote. */
private const val KEY_IMPORTED = "imported"
private const val NONE_IMPORTED = -1

/** SavedStateHandle key on the SETTINGS entry: biometric unlock was just turned on (after the PIN). */
private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled"

/** SavedStateHandle key on the SETTINGS entry: the PIN was just changed. */
private const val KEY_PIN_CHANGED = "pin_changed"

private fun enforceGuard(navController: NavHostController, lockState: LockState) {
    val target = guardNavigation(lockState, navController.currentDestination?.route) ?: return
    navController.navigate(target) {
        popUpTo(navController.graph.id) { inclusive = true }
        launchSingleTop = true
    }
}

/** Renders vault content only while unlocked; otherwise an empty background (never stale data). */
@Composable
private fun VaultGuard(lockState: LockState, content: @Composable () -> Unit) {
    if (canShowVaultContent(lockState)) {
        content()
    } else {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
    }
}
