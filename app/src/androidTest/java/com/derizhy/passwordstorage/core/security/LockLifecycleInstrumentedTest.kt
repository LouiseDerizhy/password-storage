package com.derizhy.passwordstorage.core.security

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.derizhy.passwordstorage.core.crypto.VaultFixture
import com.derizhy.passwordstorage.data.db.DbFactory
import com.derizhy.passwordstorage.data.db.VaultDatabaseHolder
import com.derizhy.passwordstorage.data.repo.EntryRepository
import com.derizhy.passwordstorage.data.repo.VaultLockedException
import com.derizhy.passwordstorage.domain.ValidatedEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Real DekVault + SQLCipher DB + DataStore lockout, wired through LockStateManager. */
@RunWith(AndroidJUnit4::class)
class LockLifecycleInstrumentedTest {
    private val fx = VaultFixture()
    private val context = fx.context
    private val dbName = "test-lock-${UUID.randomUUID()}.db"
    private val lockoutFile = File(context.filesDir, "test-lockout-${UUID.randomUUID()}.preferences_pb")
    private val scopes = mutableListOf<CoroutineScope>()

    private fun newScope() = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { scopes += it }

    private fun lockoutPolicy(scope: CoroutineScope) = LockoutPolicy(
        DataStoreLockoutStore(PreferenceDataStoreFactory.create(scope = scope, produceFile = { lockoutFile })),
        AndroidMonotonicClock(context.contentResolver),
    )

    private val holder = VaultDatabaseHolder(opener = { DbFactory.open(context, it, dbName) })
    private val repo = EntryRepository(holder)
    private val lockout = lockoutPolicy(newScope())
    private val manager = LockStateManager(fx.vault(), holder, lockout, newScope())

    @After fun tearDown() = runBlocking {
        holder.close()
        scopes.forEach { it.cancel() }
        fx.close()
        context.deleteDatabase(dbName)
        lockoutFile.delete()
        Unit
    }

    private fun assertLocked(block: suspend () -> Unit) = runBlocking {
        try {
            block()
            fail("expected VaultLockedException")
        } catch (expected: VaultLockedException) {
        }
    }

    @Test fun setupUnlockLockCycleGatesTheRepository() = runBlocking {
        manager.initialize()
        assertEquals(LockState.NotSetUp, manager.state.value)
        manager.setup("20481024".toCharArray())
        assertEquals(LockState.Unlocked, manager.state.value)
        val id = repo.insert(ValidatedEntry("Google", "nikola", null, null, "pw"))

        manager.lock()
        assertEquals(LockState.Locked, manager.state.value)
        // Access is cut synchronously by lock(): no window where the DB is still usable.
        assertFalse(holder.isOpen)
        assertLocked { repo.getById(id) }
        assertLocked { repo.observeEntries(com.derizhy.passwordstorage.domain.SortMode.ALPHA_ASC) }

        assertEquals(UnlockResult.Success, manager.unlockWithPin("20481024".toCharArray()))
        assertNotNull(repo.getById(id))
    }

    @Test fun wrongPinsLockOutAndTheLockoutSurvivesARestart() = runBlocking {
        manager.initialize()
        manager.setup("20481024".toCharArray())
        manager.lock()
        repeat(4) { assertEquals(0L, (manager.unlockWithPin("11111111".toCharArray()) as UnlockResult.WrongPin).lockoutMillis) }
        val fifth = manager.unlockWithPin("11111111".toCharArray()) as UnlockResult.WrongPin
        assertEquals(5, fifth.failedAttempts)
        assertTrue(fifth.lockoutMillis in 29_000..30_000)
        assertTrue(manager.unlockWithPin("20481024".toCharArray()) is UnlockResult.LockedOut)

        // "Restart": drop the DataStore instance and read the same file again.
        scopes.first().cancel()
        Thread.sleep(200)
        val reloaded = lockoutPolicy(newScope())
        assertEquals(5, reloaded.failedAttempts())
        assertTrue(reloaded.status() is LockoutStatus.LockedOut)
    }

    @Test fun monotonicClockMovesForwardAndKnowsTheBoot() {
        val clock = AndroidMonotonicClock(context.contentResolver)
        val a = clock.elapsedRealtimeMillis()
        Thread.sleep(5)
        assertTrue(clock.elapsedRealtimeMillis() > a)
        assertNotNull("Settings.Global.BOOT_COUNT should be readable", clock.bootCount())
    }
}
