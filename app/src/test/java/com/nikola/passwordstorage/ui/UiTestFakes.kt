package com.nikola.passwordstorage.ui

import com.nikola.passwordstorage.core.crypto.BiometricCipherResult
import com.nikola.passwordstorage.core.crypto.BiometricKeys
import com.nikola.passwordstorage.core.crypto.BiometricUnlockResult
import com.nikola.passwordstorage.core.crypto.PinUnlockResult
import com.nikola.passwordstorage.core.crypto.SecretBytes
import com.nikola.passwordstorage.core.security.DatabaseGate
import com.nikola.passwordstorage.core.security.LockStateManager
import com.nikola.passwordstorage.core.security.LockoutPolicy
import com.nikola.passwordstorage.core.security.LockoutRecord
import com.nikola.passwordstorage.core.security.LockoutStore
import com.nikola.passwordstorage.core.security.MonotonicClock
import com.nikola.passwordstorage.core.security.VaultKeyAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestCoroutineScheduler
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher

/** Shared fakes for ViewModel tests: real LockStateManager/LockoutPolicy over fake keys, DB and clock. */
internal class FakeVaultKeys(var setUp: Boolean, private val correctPin: String) : VaultKeyAccess {
    /** Every PIN array handed in, so tests can check it was wiped. */
    val pinsSeen = mutableListOf<CharArray>()
    var keystoreBroken = false
    var setupFails = false
    var biometricUnlockFails = false
    var enabledBiometric = false

    override suspend fun isSetUp() = setUp

    override suspend fun setupWithPin(pin: CharArray): SecretBytes {
        pinsSeen += pin
        if (setupFails) throw IllegalStateException("keystore unavailable")
        setUp = true
        return SecretBytes(ByteArray(32) { 1 })
    }

    override suspend fun unlockWithPin(pin: CharArray): PinUnlockResult {
        pinsSeen += pin
        if (keystoreBroken) return PinUnlockResult.KeystoreFailure(IllegalStateException("broken"))
        return if (pin.contentEquals(correctPin.toCharArray())) {
            PinUnlockResult.Success(SecretBytes(ByteArray(32) { 1 }))
        } else {
            PinUnlockResult.WrongPin(AEADBadTagException())
        }
    }

    override suspend fun unlockWithBiometricCipher(authenticatedCipher: Cipher): BiometricUnlockResult =
        if (biometricUnlockFails) {
            BiometricUnlockResult.Failed(IllegalStateException("bad cipher"))
        } else {
            BiometricUnlockResult.Success(SecretBytes(ByteArray(32) { 1 }))
        }

    override suspend fun enableBiometric(dek: SecretBytes, authenticatedCipher: Cipher) {
        enabledBiometric = true
    }
}

internal class FakeDatabase : DatabaseGate {
    var isOpen = false
    override suspend fun open(dek: SecretBytes) { isOpen = true }
    override fun detach() = Unit
    override suspend fun close() { isOpen = false }
}

internal class FakeBiometricKeys(
    var enabled: Boolean = false,
    var unlockCipher: BiometricCipherResult = BiometricCipherResult.NotEnabled,
    var enrollmentCipher: BiometricCipherResult = BiometricCipherResult.Ready(newCipher()),
) : BiometricKeys {
    var disableCalls = 0
    var unlockCipherCalls = 0

    override suspend fun isBiometricEnabled() = enabled
    override suspend fun biometricEnrollmentCipher() = enrollmentCipher
    override suspend fun biometricUnlockCipher(): BiometricCipherResult {
        unlockCipherCalls++
        return unlockCipher
    }
    override suspend fun disableBiometric() {
        disableCalls++
        enabled = false
    }
}

/** Monotonic clock driven by the coroutine test scheduler's virtual time. */
internal class VirtualClock(private val scheduler: TestCoroutineScheduler) : MonotonicClock {
    override fun elapsedRealtimeMillis() = 1_000_000 + scheduler.currentTime
    override fun bootCount() = 1
}

internal class MemoryLockoutStore : LockoutStore {
    var record = LockoutRecord()
    override suspend fun read() = record
    override suspend fun write(record: LockoutRecord) { this.record = record }
}

internal class Vault(scheduler: TestCoroutineScheduler, setUp: Boolean, correctPin: String) {
    val keys = FakeVaultKeys(setUp, correctPin)
    val db = FakeDatabase()
    val lockout = LockoutPolicy(MemoryLockoutStore(), VirtualClock(scheduler))
    val manager = LockStateManager(keys, db, lockout, CoroutineScope(Dispatchers.Unconfined))
}

internal fun newCipher(): Cipher = Cipher.getInstance("AES/GCM/NoPadding")

internal fun String.digits(): List<Int> = map { it - '0' }
