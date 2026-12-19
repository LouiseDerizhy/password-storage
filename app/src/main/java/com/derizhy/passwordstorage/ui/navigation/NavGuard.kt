package com.derizhy.passwordstorage.ui.navigation

import com.derizhy.passwordstorage.core.security.LockState

internal object Routes {
    const val SETUP: String = "setup"
    const val LOCK: String = "lock"
    const val LIST: String = "list"
    const val DETAIL: String = "entry/{id}"
    const val EDIT: String = "edit?id={id}"
    const val SETTINGS: String = "settings"
    const val CHANGE_PIN: String = "settings/change-pin"
    const val EXPORT: String = "settings/export"
    const val IMPORT: String = "settings/import"
    const val ENABLE_BIOMETRIC: String = "settings/enable-biometric"

    /** Screens that need an unlocked vault. Reachable only while unlocked. */
    val VAULT_ROUTES: Set<String> = setOf(LIST, DETAIL, EDIT, SETTINGS, CHANGE_PIN, EXPORT, IMPORT, ENABLE_BIOMETRIC)

    fun detail(id: Long): String = "entry/$id"
    fun edit(id: Long? = null): String = if (id == null) "edit" else "edit?id=$id"
}

/**
 * security.md §2 guard: given the lock state and the current route, where must the app be?
 * Returns the route to force-navigate to (clearing the back stack), or null to stay.
 */
internal fun guardNavigation(state: LockState, currentRoute: String?): String? = when (state) {
    LockState.Loading -> null
    LockState.NotSetUp -> Routes.SETUP.takeIf { currentRoute != Routes.SETUP }
    LockState.Locked -> Routes.LOCK.takeIf { currentRoute != Routes.LOCK }
    // SETUP stays put after setup() unlocks: it still has to show the optional biometric offer,
    // then navigates to LIST itself. No vault data is reachable from the setup screen.
    LockState.Unlocked -> Routes.LIST.takeIf {
        currentRoute == null || (currentRoute !in Routes.VAULT_ROUTES && currentRoute != Routes.SETUP)
    }
}

/** Start destination for a freshly created NavHost. */
internal fun startRouteFor(state: LockState): String = guardNavigation(state, currentRoute = null) ?: Routes.LOCK

/** Second line of defence: a vault screen renders its content only while unlocked. */
internal fun canShowVaultContent(state: LockState): Boolean = state == LockState.Unlocked

/**
 * A picked import file is waiting: open the import screen? Only while unlocked and on a vault screen
 * (never over setup or lock), and not if it is already showing (its ViewModel takes the file).
 */
internal fun shouldOpenImport(state: LockState, currentRoute: String?, filePending: Boolean): Boolean =
    filePending && state == LockState.Unlocked && currentRoute in Routes.VAULT_ROUTES && currentRoute != Routes.IMPORT
