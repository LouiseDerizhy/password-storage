package com.nikola.passwordstorage.core.security

import com.nikola.passwordstorage.core.crypto.BiometricUnlockResult
import com.nikola.passwordstorage.core.crypto.PinUnlockResult
import com.nikola.passwordstorage.core.crypto.SecretBytes
import com.nikola.passwordstorage.data.repo.VaultLockedException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher

class LockStateManagerTest {

    private val correctPin = "20481024"

    private class FakeKeys(var setUp: Boolean = true, val correctPin: String) : VaultKeyAccess {
        val issued = mutableListOf<ByteArray>()
        var unlockCalls = 0
        var keystoreBroken = false
        var gate: CompletableDeferred<Unit>? = null
        var enabledWith: ByteArray? = null

        private fun newDek() = ByteArray(32) { 7 }.also { issued += it }

        override suspend fun isSetUp() = setUp
        override suspend fun setupWithPin(pin: CharArray): SecretBytes {
            pin.fill('\u0000')
            setUp = true
            return SecretBytes(newDek())
        }

        override suspend fun unlockWithPin(pin: CharArray): PinUnlockResult {
            unlockCalls++
            val ok = String(pin) == correctPin
            pin.fill('\u0000')
            gate?.await()
            if (keystoreBroken) return PinUnlockResult.KeystoreFailure(IllegalStateException("broken"))
            return if (ok) PinUnlockResult.Success(SecretBytes(newDek())) else PinUnlockResult.WrongPin(AEADBadTagException())
        }

        override suspend fun unlockWithBiometricCipher(authenticatedCipher: Cipher) =
            BiometricUnlockResult.Success(SecretBytes(newDek()))

        override suspend fun enableBiometric(dek: SecretBytes, authenticatedCipher: Cipher) {
            enabledWith = dek.copyBytes()
        }
    }

    private class FakeDb : DatabaseGate {
        var openWith: ByteArray? = null
        var opens = 0
        var closes = 0
        var detachedSynchronously = false
        val isOpen get() = openWith != null
        override fun detach() { if (openWith != null) detachedSynchronously = true }
        override suspend fun open(dek: SecretBytes) {
            if (openWith == null) {
                openWith = dek.copyBytes()
                opens++
            }
        }
        override suspend fun close() {
            if (openWith != null) closes++
            openWith = null
        }
    }

    private class Clock(var t: Long = 0) : MonotonicClock {
        override fun elapsedRealtimeMillis() = t
        override fun bootCount() = 1
    }

    private class Store : LockoutStore {
        var r = LockoutRecord()
        override suspend fun read() = r
        override suspend fun write(record: LockoutRecord) { r = record }
    }

    private val keys = FakeKeys(correctPin = correctPin)
    private val db = FakeDb()
    private val clock = Clock()
    private val lockout = LockoutPolicy(Store(), clock)

    // Unconfined: lock()'s DB-close job runs immediately, so tests can assert synchronously.
    private val manager = LockStateManager(keys, db, lockout, CoroutineScope(Dispatchers.Unconfined))

    private fun pin(s: String = correctPin) = s.toCharArray()
    private val cipher: Cipher get() = Cipher.getInstance("AES/GCM/NoPadding")

    private suspend fun unlocked() {
        manager.initialize()
        assertEquals(UnlockResult.Success, manager.unlockWithPin(pin()))
    }

    // ---- states -----------------------------------------------------------------------------------

    @Test fun `starts Loading, then Locked when a vault exists`() = runBlocking {
        assertEquals(LockState.Loading, manager.state.value)
        manager.initialize()
        assertEquals(LockState.Locked, manager.state.value)
    }

    @Test fun `NotSetUp without a vault, setup leaves it unlocked with the DB open`() = runBlocking {
        keys.setUp = false
        manager.initialize()
        assertEquals(LockState.NotSetUp, manager.state.value)
        val p = pin()
        manager.setup(p)
        assertTrue(p.all { it == '\u0000' })
        assertEquals(LockState.Unlocked, manager.state.value)
        assertArrayEquals(keys.issued.last(), db.openWith)
    }

    @Test fun `unlock opens the DB with the DEK`() = runBlocking {
        unlocked()
        assertEquals(LockState.Unlocked, manager.state.value)
        assertArrayEquals(ByteArray(32) { 7 }, db.openWith)
    }

    // ---- skill: Lock → DEK zeroed, DB closed ------------------------------------------------------

    @Test fun `lock zeroes the DEK, drops it and closes the DB`() = runBlocking {
        unlocked()
        val dekArray = keys.issued.last()
        manager.lock()
        assertTrue("access must be cut synchronously inside lock()", db.detachedSynchronously)
        assertEquals(LockState.Locked, manager.state.value)
        assertTrue("DEK must be zeroed", dekArray.all { it == 0.toByte() })
        assertFalse(db.isOpen)
        assertEquals(1, db.closes)
        // No DEK left: biometric enrollment needs an unlocked vault.
        try {
            manager.enableBiometric(cipher)
            fail("enableBiometric must fail while locked")
        } catch (expected: VaultLockedException) {
        }
    }

    @Test fun `lock is idempotent and a no-op before setup`() = runBlocking {
        keys.setUp = false
        manager.initialize()
        manager.lock()
        assertEquals(LockState.NotSetUp, manager.state.value)

        val m2 = LockStateManager(FakeKeys(correctPin = correctPin), FakeDb(), lockout, CoroutineScope(Dispatchers.Unconfined))
        m2.initialize()
        m2.lock()
        m2.lock()
        assertEquals(LockState.Locked, m2.state.value)
    }

    @Test fun `can unlock again after locking`() = runBlocking {
        unlocked()
        manager.lock()
        assertEquals(UnlockResult.Success, manager.unlockWithPin(pin()))
        assertEquals(LockState.Unlocked, manager.state.value)
        assertTrue(db.isOpen)
    }

    // ---- lockout integration -----------------------------------------------------------------------

    @Test fun `wrong PINs count, fifth starts a 30s lockout, then the vault is not even asked`() = runBlocking {
        manager.initialize()
        repeat(4) { i ->
            assertEquals(UnlockResult.WrongPin(failedAttempts = i + 1, lockoutMillis = 0), manager.unlockWithPin(pin("00000000")))
        }
        assertEquals(UnlockResult.WrongPin(5, 30_000), manager.unlockWithPin(pin("00000000")))
        val callsBefore = keys.unlockCalls
        val p = pin()
        assertEquals(UnlockResult.LockedOut(30_000), manager.unlockWithPin(p))
        assertEquals(callsBefore, keys.unlockCalls)
        assertTrue("PIN wiped even when denied", p.all { it == '\u0000' })
        assertEquals(LockState.Locked, manager.state.value)

        clock.t += 30_000
        assertEquals(UnlockResult.Success, manager.unlockWithPin(pin()))
        assertEquals(0, lockout.failedAttempts())
    }

    @Test fun `keystore failure is not counted as a wrong PIN`() = runBlocking {
        manager.initialize()
        keys.keystoreBroken = true
        repeat(6) { assertTrue(manager.unlockWithPin(pin()) is UnlockResult.KeystoreFailure) }
        assertEquals(0, lockout.failedAttempts())
        assertEquals(LockoutStatus.Open, lockout.status())
    }

    @Test fun `biometric success resets the lockout counter`() = runBlocking {
        manager.initialize()
        repeat(3) { manager.unlockWithPin(pin("11111111")) }
        assertEquals(UnlockResult.Success, manager.unlockWithBiometric(cipher))
        assertEquals(0, lockout.failedAttempts())
        assertEquals(LockState.Unlocked, manager.state.value)
    }

    // ---- races ---------------------------------------------------------------------------------------

    @Test fun `lock during an in-flight unlock discards the new DEK and stays locked`() = runBlocking {
        manager.initialize()
        val gate = CompletableDeferred<Unit>()
        keys.gate = gate
        val result = async(Dispatchers.Default) { manager.unlockWithPin(pin()) }
        while (keys.unlockCalls == 0) Thread.yield()
        manager.lock() // app went to background while Argon2 was running
        gate.complete(Unit)
        assertEquals(UnlockResult.Interrupted, result.await())
        assertEquals(LockState.Locked, manager.state.value)
        assertFalse(db.isOpen)
        assertTrue("discarded DEK must be zeroed", keys.issued.last().all { it == 0.toByte() })
    }

    // ---- biometric enrollment uses a copy -------------------------------------------------------------

    @Test fun `enableBiometric passes a copy of the DEK and wipes it afterwards`() = runBlocking {
        unlocked()
        manager.enableBiometric(cipher)
        assertArrayEquals(ByteArray(32) { 7 }, keys.enabledWith)
        assertTrue("the held DEK itself stays intact", keys.issued.last().all { it == 7.toByte() })
    }
}
