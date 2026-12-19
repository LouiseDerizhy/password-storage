package com.derizhy.passwordstorage.core.security

import com.derizhy.passwordstorage.core.crypto.BiometricUnlockResult
import com.derizhy.passwordstorage.core.crypto.PinChangeResult
import com.derizhy.passwordstorage.core.crypto.PinUnlockResult
import com.derizhy.passwordstorage.core.crypto.SecretBytes
import com.derizhy.passwordstorage.data.repo.VaultLockedException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.crypto.Cipher

/** What LockStateManager needs from the key hierarchy (implemented by DekVault). */
public interface VaultKeyAccess {
    public suspend fun isSetUp(): Boolean
    public suspend fun setupWithPin(pin: CharArray): SecretBytes
    public suspend fun unlockWithPin(pin: CharArray): PinUnlockResult
    public suspend fun unlockWithBiometricCipher(authenticatedCipher: Cipher): BiometricUnlockResult
    public suspend fun enableBiometric(dek: SecretBytes, authenticatedCipher: Cipher)

    /** Re-wraps the DEK under [new] after verifying [current]. Wipes both arrays. */
    public suspend fun changePin(current: CharArray, new: CharArray): PinChangeResult
}

/** What LockStateManager needs from the database (implemented by VaultDatabaseHolder). */
public interface DatabaseGate {
    public suspend fun open(dek: SecretBytes)

    /** Synchronously cuts off all access (repository calls fail from now on); [close] finishes up. */
    public fun detach()
    public suspend fun close()
}

public sealed interface LockState {
    /** Not yet known whether a vault exists (first frames after start). Show nothing. */
    public data object Loading : LockState
    public data object NotSetUp : LockState
    public data object Locked : LockState
    public data object Unlocked : LockState
}

public sealed interface UnlockResult {
    public data object Success : UnlockResult

    /** [lockoutMillis] > 0 when this failure started a lockout. */
    public data class WrongPin(val failedAttempts: Int, val lockoutMillis: Long) : UnlockResult
    public data class LockedOut(val remainingMillis: Long) : UnlockResult

    /** The vault cannot be decrypted on this device (Keystore key lost / data corrupted). Not counted. */
    public data class KeystoreFailure(val cause: Throwable) : UnlockResult

    /** Biometric unlock failed (bad/unauthorized cipher). Not counted against the PIN lockout. */
    public data class BiometricFailed(val cause: Throwable) : UnlockResult
    public data object NotSetUp : UnlockResult

    /** The app locked (went to background) while this unlock was running; the DEK was discarded. */
    public data object Interrupted : UnlockResult
}

/** Result of checking the PIN while already unlocked (Change PIN). */
public sealed interface PinCheckResult {
    public data object Success : PinCheckResult

    /** Counted against the same lockout as the lock screen. [lockoutMillis] > 0 when this started one. */
    public data class WrongPin(val failedAttempts: Int, val lockoutMillis: Long) : PinCheckResult
    public data class LockedOut(val remainingMillis: Long) : PinCheckResult

    /** Not counted. */
    public data class KeystoreFailure(val cause: Throwable) : PinCheckResult

    /** The vault is not unlocked; nothing was checked or counted. */
    public data object VaultLocked : PinCheckResult

    /** Biometric re-authentication did not prove the DEK. Not counted against the PIN lockout. */
    public data class BiometricFailed(val cause: Throwable) : PinCheckResult
}

/**
 * Owns the unlocked state (security.md §2). While unlocked it holds the only in-memory DEK and the
 * database is open; [lock] zeroes the DEK immediately, drops the reference and closes the DB.
 *
 * Every PIN passed in is wiped before the call returns, on every path.
 */
public class LockStateManager(
    private val keys: VaultKeyAccess,
    private val database: DatabaseGate,
    private val lockout: LockoutPolicy,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow<LockState>(LockState.Loading)
    public val state: StateFlow<LockState> = _state.asStateFlow()

    /** Serializes DB open/close. */
    private val dbMutex = Mutex()

    /** Guards [dek], [epoch] and [_state] transitions; never held across suspension. */
    private val sync = Any()
    private var dek: SecretBytes? = null

    /** Incremented by every [lock]; an unlock that started in an older epoch is discarded. */
    private var epoch = 0L

    public suspend fun initialize() {
        val setUp = keys.isSetUp()
        synchronized(sync) {
            if (_state.value == LockState.Loading) {
                _state.value = if (setUp) LockState.Locked else LockState.NotSetUp
            }
        }
    }

    /** First launch. Creates the vault and leaves it unlocked. */
    public suspend fun setup(pin: CharArray) {
        val startEpoch = synchronized(sync) { epoch }
        val newDek = try {
            check(_state.value == LockState.NotSetUp) { "Vault already set up" }
            keys.setupWithPin(pin)
        } finally {
            pin.fill('\u0000')
        }
        if (!becomeUnlocked(newDek, startEpoch)) {
            synchronized(sync) { _state.value = LockState.Locked }
        }
    }

    public suspend fun unlockWithPin(pin: CharArray): UnlockResult {
        val startEpoch = synchronized(sync) { epoch }
        val ticket = when (val attempt = lockout.beginAttempt()) {
            is LockoutPolicy.Attempt.Denied -> {
                pin.fill('\u0000')
                return UnlockResult.LockedOut(attempt.remainingMillis)
            }
            is LockoutPolicy.Attempt.Permitted -> attempt.ticket
        }
        val result = try {
            keys.unlockWithPin(pin)
        } catch (t: Throwable) {
            lockout.refund(ticket)
            throw t
        } finally {
            pin.fill('\u0000')
        }
        return when (result) {
            is PinUnlockResult.Success -> {
                lockout.recordSuccess()
                if (becomeUnlocked(result.dek, startEpoch)) UnlockResult.Success else UnlockResult.Interrupted
            }
            is PinUnlockResult.WrongPin -> {
                val remaining = (lockout.status() as? LockoutStatus.LockedOut)?.remainingMillis ?: 0
                UnlockResult.WrongPin(lockout.failedAttempts(), remaining)
            }
            is PinUnlockResult.KeystoreFailure -> {
                lockout.refund(ticket)
                UnlockResult.KeystoreFailure(result.cause)
            }
            PinUnlockResult.NotSetUp -> {
                lockout.refund(ticket)
                UnlockResult.NotSetUp
            }
        }
    }

    /** [authenticatedCipher] comes from a successful BiometricPrompt (CryptoObject). */
    public suspend fun unlockWithBiometric(authenticatedCipher: Cipher): UnlockResult {
        val startEpoch = synchronized(sync) { epoch }
        return when (val result = keys.unlockWithBiometricCipher(authenticatedCipher)) {
            is BiometricUnlockResult.Success -> {
                lockout.recordSuccess()
                if (becomeUnlocked(result.dek, startEpoch)) UnlockResult.Success else UnlockResult.Interrupted
            }
            is BiometricUnlockResult.Failed -> UnlockResult.BiometricFailed(result.cause)
            BiometricUnlockResult.NotEnabled -> UnlockResult.NotSetUp
        }
    }

    /** Wraps the in-memory DEK for biometric unlock. Requires the vault to be unlocked. */
    public suspend fun enableBiometric(authenticatedCipher: Cipher) {
        // Work on a copy so a concurrent lock() can wipe the original safely.
        val copy = synchronized(sync) { dek?.let { SecretBytes(it.copyBytes()) } } ?: throw VaultLockedException()
        copy.use { keys.enableBiometric(it, authenticatedCipher) }
    }

    /**
     * Checks the PIN while unlocked (Change PIN step 1). Counts toward the lock-screen lockout; a
     * correct PIN resets the counter, like an unlock. The DEK unwrapped for the check is wiped at
     * once; the held DEK is not touched. [pin] is wiped.
     */
    public suspend fun verifyPin(pin: CharArray): PinCheckResult =
        countedPinCheck(pin) {
            when (val r = keys.unlockWithPin(pin)) {
                is PinUnlockResult.Success -> {
                    r.dek.wipe()
                    CheckOutcome.Correct
                }
                is PinUnlockResult.WrongPin -> CheckOutcome.Wrong
                is PinUnlockResult.KeystoreFailure -> CheckOutcome.Keystore(r.cause)
                PinUnlockResult.NotSetUp -> CheckOutcome.Keystore(IllegalStateException("not set up"))
            }
        }

    /**
     * v2-features.md §1: replaces the PIN. The current PIN is verified by unwrapping the DEK, and the
     * attempt counts toward the same lockout. Requires the vault to be unlocked. Both arrays are wiped.
     * If the key store throws (e.g. the write fails), the attempt is refunded, the old PIN stays valid
     * and the exception propagates.
     */
    public suspend fun changePin(current: CharArray, new: CharArray): PinCheckResult {
        try {
            return countedPinCheck(current) {
                when (val r = keys.changePin(current, new)) {
                    PinChangeResult.Success -> CheckOutcome.Correct
                    is PinChangeResult.WrongPin -> CheckOutcome.Wrong
                    is PinChangeResult.KeystoreFailure -> CheckOutcome.Keystore(r.cause)
                    PinChangeResult.NotSetUp -> CheckOutcome.Keystore(IllegalStateException("not set up"))
                }
            }
        } finally {
            new.fill('\u0000')
        }
    }

    /**
     * Re-authentication with biometrics while unlocked (export, security.md §6). Crypto-backed, not
     * a yes/no prompt: [authenticatedCipher] (from BiometricPrompt + CryptoObject) must unwrap
     * wrapped_bio to the very DEK this manager holds. Compared in constant time; both copies wiped.
     * Not counted against the PIN lockout (like biometric unlock); success resets it.
     */
    public suspend fun verifyBiometric(authenticatedCipher: Cipher): PinCheckResult {
        if (_state.value != LockState.Unlocked) return PinCheckResult.VaultLocked
        val held = synchronized(sync) { dek?.let { SecretBytes(it.copyBytes()) } } ?: return PinCheckResult.VaultLocked
        return held.use {
            when (val r = keys.unlockWithBiometricCipher(authenticatedCipher)) {
                is BiometricUnlockResult.Success -> r.dek.use { unwrapped ->
                    if (constantTimeEquals(unwrapped.bytes(), held.bytes())) {
                        lockout.recordSuccess()
                        PinCheckResult.Success
                    } else {
                        PinCheckResult.BiometricFailed(IllegalStateException("Biometric key does not match the vault"))
                    }
                }
                is BiometricUnlockResult.Failed -> PinCheckResult.BiometricFailed(r.cause)
                BiometricUnlockResult.NotEnabled -> PinCheckResult.BiometricFailed(IllegalStateException("Biometric not enabled"))
            }
        }
    }

    private fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean {
        if (a.size != b.size) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
        return diff == 0
    }

    private sealed interface CheckOutcome {
        data object Correct : CheckOutcome
        data object Wrong : CheckOutcome
        data class Keystore(val cause: Throwable) : CheckOutcome
    }

    /** Lockout bookkeeping shared by [verifyPin] and [changePin]. Always wipes [pin]. */
    private suspend fun countedPinCheck(pin: CharArray, check: suspend () -> CheckOutcome): PinCheckResult {
        try {
            if (_state.value != LockState.Unlocked) return PinCheckResult.VaultLocked
            val ticket = when (val attempt = lockout.beginAttempt()) {
                is LockoutPolicy.Attempt.Denied -> return PinCheckResult.LockedOut(attempt.remainingMillis)
                is LockoutPolicy.Attempt.Permitted -> attempt.ticket
            }
            val outcome = try {
                check()
            } catch (t: Throwable) {
                lockout.refund(ticket)
                throw t
            }
            return when (outcome) {
                CheckOutcome.Correct -> {
                    lockout.recordSuccess()
                    PinCheckResult.Success
                }
                CheckOutcome.Wrong -> {
                    val remaining = (lockout.status() as? LockoutStatus.LockedOut)?.remainingMillis ?: 0
                    PinCheckResult.WrongPin(lockout.failedAttempts(), remaining)
                }
                is CheckOutcome.Keystore -> {
                    lockout.refund(ticket)
                    PinCheckResult.KeystoreFailure(outcome.cause)
                }
            }
        } finally {
            pin.fill('\u0000')
        }
    }

    /**
     * Locks now: state → Locked, repository access cut and DEK zeroed synchronously; the DB file
     * handle closes right after.
     * Safe to call from any thread, any number of times. No-op before a vault exists.
     */
    public fun lock() {
        val toWipe: SecretBytes?
        synchronized(sync) {
            epoch++
            when (_state.value) {
                LockState.Loading, LockState.NotSetUp -> return
                LockState.Locked, LockState.Unlocked -> Unit
            }
            toWipe = dek
            dek = null
            _state.value = LockState.Locked
            database.detach()
        }
        toWipe?.wipe()
        scope.launch {
            dbMutex.withLock {
                // A newer unlock may already have reopened it; only close if still locked.
                if (_state.value != LockState.Unlocked) database.close()
            }
        }
    }

    /** Opens the DB and publishes Unlocked, unless a lock happened since [startEpoch]. */
    private suspend fun becomeUnlocked(newDek: SecretBytes, startEpoch: Long): Boolean {
        if (synchronized(sync) { epoch != startEpoch }) {
            newDek.wipe()
            return false
        }
        dbMutex.withLock {
            try {
                database.open(newDek)
            } catch (t: Throwable) {
                newDek.wipe()
                throw t
            }
            val published = synchronized(sync) {
                if (epoch != startEpoch) {
                    false
                } else {
                    dek?.wipe()
                    dek = newDek
                    _state.value = LockState.Unlocked
                    true
                }
            }
            if (!published) {
                newDek.wipe()
                database.close()
            }
            return published
        }
    }
}
