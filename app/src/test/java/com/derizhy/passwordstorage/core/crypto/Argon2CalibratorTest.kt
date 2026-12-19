package com.derizhy.passwordstorage.core.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Argon2CalibratorTest {

    private val mib = 1024

    /** Fake device: time is linear in iterations and memory. Records every measured param set. */
    private class FakeDevice(
        val msPerIterAt64MiB: Double,
        val maxMemoryKiB: Int = Int.MAX_VALUE,
    ) {
        val measured = mutableListOf<Argon2Params>()
        fun measure(p: Argon2Params): Long? {
            measured += p
            if (p.memoryKiB > maxMemoryKiB) return null
            return (msPerIterAt64MiB * p.iterations * p.memoryKiB / (64 * 1024)).toLong()
        }
    }

    private fun calibrate(d: FakeDevice) = Argon2Calibrator(d::measure).calibrate()

    @Test fun `start params already in range are kept with a single measurement`() {
        val d = FakeDevice(msPerIterAt64MiB = 250.0) // 3 x 250 = 750 ms
        assertEquals(Argon2Params(64 * mib, 3, 1), calibrate(d))
        assertEquals(1, d.measured.size)
    }

    @Test fun `fast device raises iterations into the target window`() {
        val d = FakeDevice(msPerIterAt64MiB = 100.0) // 300 ms -> t=8 -> 800 ms
        assertEquals(Argon2Params(64 * mib, 8, 1), calibrate(d))
    }

    @Test fun `slow device lowers iterations into the target window`() {
        val d = FakeDevice(msPerIterAt64MiB = 600.0) // 1800 ms -> t=1 -> 600 ms
        assertEquals(Argon2Params(64 * mib, 1, 1), calibrate(d))
    }

    @Test fun `very slow device keeps memory and accepts minimum iterations`() {
        val d = FakeDevice(msPerIterAt64MiB = 1500.0)
        assertEquals(Argon2Params(64 * mib, 1, 1), calibrate(d))
    }

    @Test fun `very fast device is capped at max iterations`() {
        val d = FakeDevice(msPerIterAt64MiB = 10.0)
        assertEquals(Argon2Params(64 * mib, Argon2Calibrator.MAX_ITERATIONS, 1), calibrate(d))
    }

    @Test fun `allocation failure halves memory and keeps at least 2 iterations below 46 MiB`() {
        val d = FakeDevice(msPerIterAt64MiB = 2000.0, maxMemoryKiB = 40 * mib) // 32 MiB: 1000 ms/iter
        val p = calibrate(d)
        assertEquals(32 * mib, p.memoryKiB)
        assertEquals(2, p.iterations)
    }

    @Test(expected = IllegalStateException::class)
    fun `fails rather than going below 32 MiB`() {
        calibrate(FakeDevice(msPerIterAt64MiB = 100.0, maxMemoryKiB = 16 * mib))
    }

    @Test fun `allocation failure during tuning keeps the last working params`() {
        var calls = 0
        val p = Argon2Calibrator { params ->
            calls++
            if (calls == 1) 300L else null.also { assertTrue(params.iterations > 3) }
        }.calibrate()
        assertEquals(Argon2Params(64 * mib, 3, 1), p)
    }

    @Test fun `never measures or returns params below the safety floor`() {
        listOf(1.0, 50.0, 250.0, 600.0, 3000.0).forEach { speed ->
            listOf(Int.MAX_VALUE, 40 * mib).forEach { maxMem ->
                val d = FakeDevice(speed, maxMem)
                val result = calibrate(d)
                (d.measured + result).forEach { p ->
                    assertTrue("$p memory", p.memoryKiB >= Argon2Calibrator.MIN_MEMORY_KIB)
                    assertTrue("$p iterations", p.iterations >= Argon2Calibrator.minIterations(p.memoryKiB))
                    assertTrue("$p iterations max", p.iterations <= Argon2Calibrator.MAX_ITERATIONS)
                    assertEquals(1, p.parallelism)
                }
            }
        }
    }
}
