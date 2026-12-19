package com.derizhy.passwordstorage.core.security

import com.derizhy.passwordstorage.core.crypto.BiometricUnlockResult
import com.derizhy.passwordstorage.core.crypto.PinChangeResult
import com.derizhy.passwordstorage.core.crypto.PinUnlockResult
import com.derizhy.passwordstorage.core.crypto.SecretBytes
import com.derizhy.passwordstorage.data.repo.VaultLockedException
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
            val ok = String(pin) == this.pin
            pin.fill('\u0000')
            gate?.await()
            if (keystoreBroken) return PinUnlockResult.KeystoreFailure(IllegalStateException("broken"))
            return if (ok) PinUnlockResult.Success(SecretBytes(newDek())) else PinUnlockResult.WrongPin(AEADBadTagException())
        }

        var biometricDekByte: Byte? = null

        override suspend fun unlockWithBiometricCipher(authenticatedCipher: Cipher): BiometricUnlockResult {
            val other = biometricDekByte ?: return BiometricUnlockResult.Success(SecretBytes(newDek()))
            return BiometricUnlockResult.Success(SecretBytes(ByteArray(32) { other }.also { issued += it }))
        }

        override suspend fun enableBiometric(dek: SecretBytes, authenticatedCipher: Cipher) {
            enabledWith = dek.copyBytes()
        }

        var pin = correctPin
        var changeCalls = 0
        var failChange = false

        override suspend fun changePin(current: CharArray, new: CharArray): PinChangeResult {
            changeCalls++
            val ok = String(current) == pin
            val newPin = String(new)
            current.fill('\u0000')
            new.fill('\u0000')
            if (keystoreBroken) return PinChangeResult.KeystoreFailure(IllegalStateException("broken"))
            if (!ok) return PinChangeResult.WrongPin(AEADBadTagException())
            if (failChange) throw java.io.IOException("disk")
            pin = newPin
            return PinChangeResult.Success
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

    // ---- v2 §1: verify / change PIN ------------------------------------------------------------------

    private val newPin = "73915820"

    @Test fun `change PIN while locked is refused and wipes both PINs`() = runBlocking {
        manager.initialize()
        val c = pin()
        val n = pin(newPin)
        assertEquals(PinCheckResult.VaultLocked, manager.changePin(c, n))
        assertEquals(0, keys.changeCalls)
        assertTrue(c.all { it == '\u0000' } && n.all { it == '\u0000' })
        assertEquals(0, lockout.failedAttempts())
    }

    @Test fun `change PIN success keeps the vault unlocked and the in-memory DEK`() = runBlocking {
        unlocked()
        assertEquals(PinCheckResult.Success, manager.changePin(pin(), pin(newPin)))
        assertEquals(LockState.Unlocked, manager.state.value)
        assertTrue("held DEK untouched", keys.issued.last().all { it == 7.toByte() })
        manager.lock()
        assertTrue(manager.unlockWithPin(pin()) is UnlockResult.WrongPin)
        assertEquals(UnlockResult.Success, manager.unlockWithPin(pin(newPin)))
    }

    @Test fun `wrong current PIN counts toward the same lockout as the lock screen`() = runBlocking {
        unlocked()
        repeat(4) { i ->
            assertEquals(PinCheckResult.WrongPin(i + 1, 0), manager.changePin(pin("00000000"), pin(newPin)))
        }
        assertEquals(PinCheckResult.WrongPin(5, 30_000), manager.verifyPin(pin("00000000")))
        val calls = keys.changeCalls
        assertEquals(PinCheckResult.LockedOut(30_000), manager.changePin(pin(), pin(newPin)))
        assertEquals(calls, keys.changeCalls)
        // The lock screen shares the counter.
        manager.lock()
        assertEquals(UnlockResult.LockedOut(30_000), manager.unlockWithPin(pin()))
    }

    @Test fun `correct current PIN resets the failure counter`() = runBlocking {
        unlocked()
        repeat(3) { manager.verifyPin(pin("00000000")) }
        assertEquals(3, lockout.failedAttempts())
        assertEquals(PinCheckResult.Success, manager.verifyPin(pin()))
        assertEquals(0, lockout.failedAttempts())
        repeat(2) { manager.changePin(pin("00000000"), pin(newPin)) }
        assertEquals(PinCheckResult.Success, manager.changePin(pin(), pin(newPin)))
        assertEquals(0, lockout.failedAttempts())
    }

    @Test fun `verify PIN does not replace the held DEK and wipes the one it unwrapped`() = runBlocking {
        unlocked()
        val held = keys.issued.last()
        val p = pin()
        assertEquals(PinCheckResult.Success, manager.verifyPin(p))
        assertTrue(p.all { it == '\u0000' })
        assertTrue("held DEK intact", held.all { it == 7.toByte() })
        assertTrue("verification DEK wiped", keys.issued.last().all { it == 0.toByte() })
        assertEquals(LockState.Unlocked, manager.state.value)
    }

    @Test fun `keystore failure during change is refunded, not counted`() = runBlocking {
        unlocked()
        keys.keystoreBroken = true
        repeat(6) { assertTrue(manager.changePin(pin(), pin(newPin)) is PinCheckResult.KeystoreFailure) }
        assertEquals(0, lockout.failedAttempts())
    }

    @Test fun `exception during change is refunded and rethrown`() = runBlocking {
        unlocked()
        keys.failChange = true
        try {
            manager.changePin(pin(), pin(newPin))
            fail("must rethrow")
        } catch (expected: java.io.IOException) {
        }
        assertEquals(0, lockout.failedAttempts())
        assertEquals(LockState.Unlocked, manager.state.value)
    }

    // ---- export re-auth: crypto-backed biometric (security.md §6, C5) ----------------------------------

    @Test fun `biometric re-auth succeeds only when the unwrapped DEK equals the held one`() = runBlocking {
        unlocked()
        repeat(2) { manager.verifyPin(pin("00000000")) }
        assertEquals(PinCheckResult.Success, manager.verifyBiometric(cipher))
        assertEquals("success resets the counter", 0, lockout.failedAttempts())
        assertTrue("unwrapped copy wiped", keys.issued.last().all { it == 0.toByte() })
        assertTrue("held DEK intact", keys.issued[keys.issued.size - 2].all { it == 7.toByte() })
    }

    @Test fun `biometric re-auth with a different DEK fails and is not counted`() = runBlocking {
        unlocked()
        keys.biometricDekByte = 9
        assertTrue(manager.verifyBiometric(cipher) is PinCheckResult.BiometricFailed)
        assertEquals(0, lockout.failedAttempts())
        assertTrue(keys.issued.last().all { it == 0.toByte() })
        assertEquals(LockState.Unlocked, manager.state.value)
    }

    @Test fun `biometric re-auth while locked never asks the keys`() = runBlocking {
        manager.initialize()
        val before = keys.issued.size
        assertEquals(PinCheckResult.VaultLocked, manager.verifyBiometric(cipher))
        assertEquals(before, keys.issued.size)
    }
}
