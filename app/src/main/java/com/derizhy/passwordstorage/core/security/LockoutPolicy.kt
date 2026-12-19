package com.derizhy.passwordstorage.core.security

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Monotonic time source. Never the wall clock: changing the system time must not shorten a lockout. */
public interface MonotonicClock {
    /** Milliseconds since boot (SystemClock.elapsedRealtime). */
    public fun elapsedRealtimeMillis(): Long

    /** Boot counter (Settings.Global.BOOT_COUNT), or null if unavailable. */
    public fun bootCount(): Int?
}

/** Persisted brute-force state. [lockoutEndsAtElapsed] is on the clock of boot [bootCount]. */
internal data class LockoutRecord(
    val failedAttempts: Int = 0,
    val lockoutEndsAtElapsed: Long? = null,
    val lockoutDurationMillis: Long = 0,
    val bootCount: Int? = null,
)

internal interface LockoutStore {
    suspend fun read(): LockoutRecord
    suspend fun write(record: LockoutRecord)
}

public sealed interface LockoutStatus {
    public data object Open : LockoutStatus
    public data class LockedOut(val remainingMillis: Long) : LockoutStatus
}

/**
 * security.md §3: attempts 1–4 free; from the 5th failure a 30 s lockout, doubling with each further
 * failure, capped at 1 h. The counter is persisted and reset only by a successful unlock.
 *
 * Every attempt is counted as a failure *before* the PIN is checked ([beginAttempt]); a success
 * resets it and a non-PIN error (Keystore) refunds it. Killing the app mid-check therefore cannot
 * dodge the counter. After a reboot the current lockout restarts in full, because time across
 * boots cannot be measured without trusting the wall clock.
 */
public class LockoutPolicy internal constructor(
    private val store: LockoutStore,
    private val clock: MonotonicClock,
) {
    private val mutex = Mutex()

    /** Proof that an attempt was counted; needed to refund it. */
    internal class Ticket internal constructor(internal val before: LockoutRecord)

    internal sealed interface Attempt {
        data class Permitted(val ticket: Ticket) : Attempt
        data class Denied(val remainingMillis: Long) : Attempt
    }

    public suspend fun status(): LockoutStatus = mutex.withLock {
        val remaining = remainingMillis(normalized())
        if (remaining > 0) LockoutStatus.LockedOut(remaining) else LockoutStatus.Open
    }

    public suspend fun failedAttempts(): Int = mutex.withLock { store.read().failedAttempts }

    /** Denied while locked out; otherwise counts this attempt as a failure up front. */
    internal suspend fun beginAttempt(): Attempt = mutex.withLock {
        val current = normalized()
        val remaining = remainingMillis(current)
        if (remaining > 0) return@withLock Attempt.Denied(remaining)

        val failures = current.failedAttempts + 1
        val duration = lockoutDurationFor(failures)
        val now = clock.elapsedRealtimeMillis()
        store.write(
            LockoutRecord(
                failedAttempts = failures,
                lockoutEndsAtElapsed = if (duration > 0) now + duration else null,
                lockoutDurationMillis = duration,
                bootCount = clock.bootCount(),
            ),
        )
        Attempt.Permitted(Ticket(current))
    }

    /** Successful unlock: counter and lockout reset. */
    internal suspend fun recordSuccess(): Unit = mutex.withLock { store.write(LockoutRecord()) }

    /** The attempt never reached a PIN verdict (e.g. Keystore error): undo its count. */
    internal suspend fun refund(ticket: Ticket): Unit = mutex.withLock { store.write(ticket.before) }

    /** Restarts a lockout that spans a reboot; persists the re-anchored record. */
    private suspend fun normalized(): LockoutRecord {
        val r = store.read()
        val end = r.lockoutEndsAtElapsed ?: return r
        val now = clock.elapsedRealtimeMillis()
        val boot = clock.bootCount()
        val start = end - r.lockoutDurationMillis
        val rebooted = (r.bootCount != null && boot != null && r.bootCount != boot) || now < start
        if (!rebooted) return r
        val restarted = r.copy(lockoutEndsAtElapsed = now + r.lockoutDurationMillis, bootCount = boot)
        store.write(restarted)
        return restarted
    }

    private fun remainingMillis(r: LockoutRecord): Long {
        val end = r.lockoutEndsAtElapsed ?: return 0
        return (end - clock.elapsedRealtimeMillis()).coerceIn(0, r.lockoutDurationMillis)
    }

    public companion object {
        public const val FREE_ATTEMPTS: Int = 4
        public const val BASE_LOCKOUT_MILLIS: Long = 30_000
        public const val MAX_LOCKOUT_MILLIS: Long = 60 * 60 * 1000

        /** Lockout after the [failures]-th consecutive failure. */
        public fun lockoutDurationFor(failures: Int): Long {
            if (failures <= FREE_ATTEMPTS) return 0
            val doublings = failures - FREE_ATTEMPTS - 1
            // 30 s * 2^7 already exceeds the 1 h cap; avoid shifting into overflow.
            if (doublings >= 7) return MAX_LOCKOUT_MILLIS
            return minOf(BASE_LOCKOUT_MILLIS shl doublings, MAX_LOCKOUT_MILLIS)
        }
    }
}
