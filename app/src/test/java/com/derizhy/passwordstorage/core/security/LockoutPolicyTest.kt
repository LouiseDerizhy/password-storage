package com.derizhy.passwordstorage.core.security

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LockoutPolicyTest {

    // ---- fakes -----------------------------------------------------------------------------------

    private class FakeClock(var elapsed: Long = 1_000_000, var boot: Int? = 7) : MonotonicClock {
        override fun elapsedRealtimeMillis() = elapsed
        override fun bootCount() = boot
    }

    private class MemoryStore : LockoutStore {
        var record = LockoutRecord()
        override suspend fun read() = record
        override suspend fun write(record: LockoutRecord) { this.record = record }
    }

    private val clock = FakeClock()
    private val store = MemoryStore()
    private val policy = LockoutPolicy(store, clock)

    private val sec = 1_000L
    private val min = 60 * sec

    /** One full wrong-PIN attempt; returns the lockout it caused (0 if none). */
    private suspend fun fail(): Long {
        val a = policy.beginAttempt()
        assertTrue("attempt should be permitted, was $a", a is LockoutPolicy.Attempt.Permitted)
        return remaining()
    }

    private suspend fun remaining(): Long = when (val s = policy.status()) {
        LockoutStatus.Open -> 0
        is LockoutStatus.LockedOut -> s.remainingMillis
    }

    private suspend fun failAndWaitOut(times: Int) = repeat(times) {
        val lock = fail()
        clock.elapsed += lock
    }

    // ---- the exact schedule (security.md §3) ---------------------------------------------------

    @Test fun `schedule - 4 free attempts, then 30s doubling, capped at 1h`() {
        val expected = mapOf(
            1 to 0L, 2 to 0L, 3 to 0L, 4 to 0L,
            5 to 30 * sec, 6 to 1 * min, 7 to 2 * min, 8 to 4 * min, 9 to 8 * min,
            10 to 16 * min, 11 to 32 * min, 12 to 60 * min, 13 to 60 * min, 20 to 60 * min,
        )
        expected.forEach { (failures, millis) ->
            assertEquals("after failure #$failures", millis, LockoutPolicy.lockoutDurationFor(failures))
        }
    }

    @Test fun `schedule never overflows for huge counts`() {
        listOf(30, 64, 1_000, Int.MAX_VALUE).forEach {
            assertEquals(LockoutPolicy.MAX_LOCKOUT_MILLIS, LockoutPolicy.lockoutDurationFor(it))
        }
        assertEquals(0, LockoutPolicy.lockoutDurationFor(0))
    }

    @Test fun `policy applies the schedule failure by failure`() = runBlocking {
        val observed = (1..13).map { fail().also { clock.elapsed += it } }
        assertEquals(
            listOf(0L, 0L, 0L, 0L, 30 * sec, 1 * min, 2 * min, 4 * min, 8 * min, 16 * min, 32 * min, 60 * min, 60 * min),
            observed,
        )
        assertEquals(13, policy.failedAttempts())
    }

    // ---- countdown & denial ----------------------------------------------------------------------

    @Test fun `first four failures never lock`() = runBlocking {
        repeat(4) { assertEquals(0, fail()) }
        assertEquals(LockoutStatus.Open, policy.status())
    }

    @Test fun `fifth failure locks for exactly 30 seconds and counts down`() = runBlocking {
        failAndWaitOut(4)
        assertEquals(30 * sec, fail())
        clock.elapsed += 10 * sec
        assertEquals(20 * sec, remaining())
        clock.elapsed += 19_999
        assertEquals(1L, remaining())
        clock.elapsed += 1
        assertEquals(LockoutStatus.Open, policy.status())
    }

    @Test fun `attempts are denied during lockout and do not count`() = runBlocking {
        failAndWaitOut(4)
        fail()
        clock.elapsed += 5 * sec
        val denied = policy.beginAttempt()
        assertEquals(LockoutPolicy.Attempt.Denied(25 * sec), denied)
        assertEquals(5, policy.failedAttempts())
        assertEquals(25 * sec, remaining()) // unchanged by the denied attempt
    }

    @Test fun `after a lockout expires the next failure doubles it`() = runBlocking {
        failAndWaitOut(5)
        assertEquals(1 * min, fail())
    }

    // ---- reset -------------------------------------------------------------------------------------

    @Test fun `success resets the counter and clears the lockout`() = runBlocking {
        failAndWaitOut(6)
        policy.beginAttempt()
        policy.recordSuccess()
        assertEquals(0, policy.failedAttempts())
        assertEquals(LockoutStatus.Open, policy.status())
        repeat(4) { assertEquals(0, fail()) } // back to 4 free attempts
        assertEquals(30 * sec, fail())
    }

    // ---- counted before verification ---------------------------------------------------------------

    @Test fun `an attempt that never reports back still counts (app killed mid-check)`() = runBlocking {
        repeat(5) {
            policy.beginAttempt() // no recordSuccess / refund: process died
            clock.elapsed += remaining()
        }
        assertEquals(5, policy.failedAttempts())
        // The 5th unreported attempt already triggered the lockout when it began.
        clock.elapsed -= 1
        assertEquals(1L, remaining())
    }

    @Test fun `refund undoes a counted attempt (keystore error, not a PIN verdict)`() = runBlocking {
        failAndWaitOut(4)
        repeat(10) {
            val a = policy.beginAttempt() as LockoutPolicy.Attempt.Permitted
            policy.refund(a.ticket)
        }
        assertEquals(4, policy.failedAttempts())
        assertEquals(LockoutStatus.Open, policy.status())
    }

    // ---- persistence & clock tampering -----------------------------------------------------------

    @Test fun `state survives a new policy instance (app restart)`() = runBlocking {
        failAndWaitOut(4)
        fail()
        clock.elapsed += 12 * sec
        val restarted = LockoutPolicy(store, clock)
        assertEquals(LockoutStatus.LockedOut(18 * sec), restarted.status())
        assertEquals(5, restarted.failedAttempts())
    }

    @Test fun `reboot restarts the current lockout in full`() = runBlocking {
        failAndWaitOut(5)
        fail() // 1 min lockout
        clock.boot = 8
        clock.elapsed = 5_000 // fresh uptime after reboot
        assertEquals(1 * min, remaining())
        clock.elapsed += 59 * sec
        assertEquals(1 * sec, remaining())
    }

    @Test fun `reboot is detected from uptime going backwards when boot count is unavailable`() = runBlocking {
        clock.boot = null
        failAndWaitOut(4)
        fail() // 30 s
        clock.elapsed = 100 // rebooted
        assertEquals(30 * sec, remaining())
    }

    @Test fun `remaining never exceeds the lockout duration`() = runBlocking {
        failAndWaitOut(4)
        fail()
        store.record = store.record.copy(lockoutEndsAtElapsed = clock.elapsed + 10 * min) // tampered
        assertTrue(remaining() <= 30 * sec)
    }
}
