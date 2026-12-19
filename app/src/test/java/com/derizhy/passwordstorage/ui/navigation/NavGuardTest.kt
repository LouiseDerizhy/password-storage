package com.derizhy.passwordstorage.ui.navigation

import com.derizhy.passwordstorage.core.security.LockState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavGuardTest {
    private val vaultRoutes = listOf(Routes.LIST, Routes.DETAIL, Routes.EDIT, Routes.SETTINGS, Routes.CHANGE_PIN, Routes.EXPORT, Routes.IMPORT, Routes.ENABLE_BIOMETRIC)
    private val allRoutes = vaultRoutes + listOf(Routes.SETUP, Routes.LOCK, null)

    @Test fun `locked - every route is forced to the lock screen`() {
        allRoutes.filter { it != Routes.LOCK }.forEach {
            assertEquals("from $it", Routes.LOCK, guardNavigation(LockState.Locked, it))
        }
        assertNull(guardNavigation(LockState.Locked, Routes.LOCK))
    }

    @Test fun `not set up - every route is forced to setup`() {
        allRoutes.filter { it != Routes.SETUP }.forEach {
            assertEquals("from $it", Routes.SETUP, guardNavigation(LockState.NotSetUp, it))
        }
        assertNull(guardNavigation(LockState.NotSetUp, Routes.SETUP))
    }

    @Test fun `unlocked - vault routes stay, lock and setup move to the list`() {
        vaultRoutes.forEach { assertNull("on $it", guardNavigation(LockState.Unlocked, it)) }
        assertEquals(Routes.LIST, guardNavigation(LockState.Unlocked, Routes.LOCK))
        // Setup shows the biometric offer after unlocking, then navigates itself.
        assertNull(guardNavigation(LockState.Unlocked, Routes.SETUP))
        assertEquals(Routes.LIST, guardNavigation(LockState.Unlocked, null))
    }

    @Test fun `loading - no navigation`() {
        allRoutes.forEach { assertNull(guardNavigation(LockState.Loading, it)) }
    }

    @Test fun `no vault route is ever allowed while not unlocked`() {
        listOf(LockState.Loading, LockState.NotSetUp, LockState.Locked).forEach { state ->
            assertFalse(canShowVaultContent(state))
            vaultRoutes.forEach { route ->
                val target = guardNavigation(state, route)
                assertTrue("$state on $route stays on a vault route", target == null && state == LockState.Loading || target !in vaultRoutes)
            }
        }
        assertTrue(canShowVaultContent(LockState.Unlocked))
    }

    @Test fun `start destination follows the state`() {
        assertEquals(Routes.SETUP, startRouteFor(LockState.NotSetUp))
        assertEquals(Routes.LOCK, startRouteFor(LockState.Locked))
        assertEquals(Routes.LIST, startRouteFor(LockState.Unlocked))
    }

    @Test fun `route builders`() {
        assertEquals("entry/42", Routes.detail(42))
        assertEquals("edit", Routes.edit())
        assertEquals("edit?id=7", Routes.edit(7))
    }

    @Test fun `settings and change PIN are vault routes`() {
        assertTrue(Routes.SETTINGS in Routes.VAULT_ROUTES)
        assertTrue(Routes.CHANGE_PIN in Routes.VAULT_ROUTES)
        assertTrue(Routes.EXPORT in Routes.VAULT_ROUTES)
        assertTrue(Routes.IMPORT in Routes.VAULT_ROUTES)
        assertTrue(Routes.ENABLE_BIOMETRIC in Routes.VAULT_ROUTES)
    }

    @Test
    fun `picked import file opens the import screen only while unlocked on a vault screen`() {
        for (route in vaultRoutes - Routes.IMPORT) {
            assertTrue(route, shouldOpenImport(LockState.Unlocked, route, filePending = true))
            assertFalse(route, shouldOpenImport(LockState.Unlocked, route, filePending = false))
        }
        assertFalse(shouldOpenImport(LockState.Unlocked, Routes.IMPORT, filePending = true))
        assertFalse(shouldOpenImport(LockState.Unlocked, Routes.SETUP, filePending = true))
        assertFalse(shouldOpenImport(LockState.Unlocked, null, filePending = true))
        for (state in listOf(LockState.Locked, LockState.NotSetUp, LockState.Loading)) {
            assertFalse(shouldOpenImport(state, Routes.LIST, filePending = true))
            assertFalse(shouldOpenImport(state, Routes.LOCK, filePending = true))
        }
    }
}
