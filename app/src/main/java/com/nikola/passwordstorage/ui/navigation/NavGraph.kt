package com.nikola.passwordstorage.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nikola.passwordstorage.R
import com.nikola.passwordstorage.core.security.LockState
import com.nikola.passwordstorage.ui.lock.LockRoute
import com.nikola.passwordstorage.ui.setup.SetupPinRoute
import com.nikola.passwordstorage.ui.theme.Dimens
import com.nikola.passwordstorage.ui.theme.PasswordStorageTheme

/**
 * App root. The lock state decides where the user may be (see [guardNavigation]): whenever it
 * changes, the app force-navigates and clears the back stack, so Back can never return to a vault
 * screen after locking. List/detail/edit are placeholders until their UI steps.
 */
@Composable
public fun PasswordStorageApp(lockState: LockState) {
    if (lockState == LockState.Loading) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
        return
    }
    val navController = rememberNavController()
    val startRoute = remember { startRouteFor(lockState) }

    LaunchedEffect(lockState) {
        enforceGuard(navController, lockState)
    }

    NavHost(navController = navController, startDestination = startRoute) {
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
        composable(Routes.LIST) {
            VaultGuard(lockState) { PlaceholderScreen(R.string.placeholder_list) }
        }
        composable(
            Routes.DETAIL,
            arguments = listOf(navArgument("id") { type = NavType.LongType }),
        ) {
            VaultGuard(lockState) { PlaceholderScreen(R.string.placeholder_detail) }
        }
        composable(
            Routes.EDIT,
            arguments = listOf(navArgument("id") { type = NavType.LongType; defaultValue = -1L }),
        ) {
            VaultGuard(lockState) { PlaceholderScreen(R.string.placeholder_edit) }
        }
    }
}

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

@Composable
private fun PlaceholderScreen(@StringRes subtitle: Int) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = Dimens.ScreenPaddingH),
            contentAlignment = Alignment.Center,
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
                    text = stringResource(subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@PreviewLightDark
@PreviewFontScale
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun PlaceholderScreenPreview() {
    PasswordStorageTheme {
        PlaceholderScreen(R.string.placeholder_list)
    }
}
