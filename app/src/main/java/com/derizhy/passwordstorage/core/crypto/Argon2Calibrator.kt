package com.derizhy.passwordstorage.core.crypto

import kotlin.math.roundToInt

/** Argon2id cost parameters. Stored with the salt so every unlock uses identical values. */
public data class Argon2Params(
    val memoryKiB: Int,
    val iterations: Int,
    val parallelism: Int,
)

/**
 * Picks Argon2id params so one derivation takes ~500–1000 ms on this device (security.md §1).
 *
 * Start: 64 MiB, t=3, p=1. Memory is only lowered if it cannot be allocated (halving, floor 32 MiB);
 * time is tuned with iterations. Below 46 MiB at least 2 iterations are kept (OWASP minimums).
 * If the device is too slow even at the minimum, the slower-but-safe params are accepted.
 *
 * [measureMillis] runs one derivation and returns its duration, or null if memory allocation failed.
 * Pure logic: unit-tested on the JVM with a fake clock.
 */
internal class Argon2Calibrator(private val measureMillis: (Argon2Params) -> Long?) {

    fun calibrate(): Argon2Params {
        var memory = START_MEMORY_KIB
        var iterations = START_ITERATIONS
        var millis: Long
        while (true) {
            val measured = measureMillis(Argon2Params(memory, iterations, PARALLELISM))
            if (measured != null) {
                millis = measured
                break
            }
            memory /= 2
            check(memory >= MIN_MEMORY_KIB) { "Argon2 cannot allocate ${MIN_MEMORY_KIB / 1024} MiB" }
            iterations = maxOf(iterations, minIterations(memory))
        }

        repeat(MAX_ROUNDS) {
            if (millis in TARGET_MIN_MS..TARGET_MAX_MS) return Argon2Params(memory, iterations, PARALLELISM)
            val next = (iterations * TARGET_MID_MS.toDouble() / millis.coerceAtLeast(1))
                .roundToInt()
                .coerceIn(minIterations(memory), MAX_ITERATIONS)
            if (next == iterations) return Argon2Params(memory, iterations, PARALLELISM)
            val measured = measureMillis(Argon2Params(memory, next, PARALLELISM))
                ?: return Argon2Params(memory, iterations, PARALLELISM)
            iterations = next
            millis = measured
        }
        return Argon2Params(memory, iterations, PARALLELISM)
    }

    companion object {
        const val START_MEMORY_KIB: Int = 64 * 1024
        const val MIN_MEMORY_KIB: Int = 32 * 1024
        const val START_ITERATIONS: Int = 3
        const val MAX_ITERATIONS: Int = 16
        const val PARALLELISM: Int = 1
        const val TARGET_MIN_MS: Long = 500
        const val TARGET_MAX_MS: Long = 1000
        const val TARGET_MID_MS: Long = 750
        const val MAX_ROUNDS: Int = 4
        private const val ONE_ITERATION_MIN_MEMORY_KIB = 46 * 1024

        fun minIterations(memoryKiB: Int): Int = if (memoryKiB >= ONE_ITERATION_MIN_MEMORY_KIB) 1 else 2
    }
}
