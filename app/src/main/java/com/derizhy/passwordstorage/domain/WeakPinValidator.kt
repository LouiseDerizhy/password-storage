package com.derizhy.passwordstorage.domain

/**
 * v2-features.md §1: rejects PINs that are among the first an attacker would try. Applied in the UI
 * layer (Setup PIN and Change PIN), not in the crypto layer. Pure Kotlin; never copies the PIN into
 * a String and never modifies the array.
 *
 * Weak:
 * - all digits identical (`11111111`);
 * - strictly ascending or descending by one, including runs that wrap past 9→0 / 0→9
 *   (`12345678`, `87654321`, `78901234`);
 * - a repeated 2- or 4-digit pattern (`12121212`, `12341234`).
 */
public object WeakPinValidator {

    /** Returns false for input that is not all digits: format is checked elsewhere. */
    public fun isWeak(pin: CharArray): Boolean {
        if (pin.isEmpty() || pin.any { it !in '0'..'9' }) return false
        return isRun(pin, step = 1) || isRun(pin, step = -1) || hasPeriod(pin, 2) || hasPeriod(pin, 4)
    }

    /** Every digit is the previous one plus [step], modulo 10. */
    private fun isRun(pin: CharArray, step: Int): Boolean =
        (1 until pin.size).all { i -> (pin[i] - '0') == Math.floorMod((pin[i - 1] - '0') + step, 10) }

    /** The PIN is one block of [period] digits repeated. Period 2 also covers all-identical digits. */
    private fun hasPeriod(pin: CharArray, period: Int): Boolean =
        pin.size > period && pin.size % period == 0 && (period until pin.size).all { i -> pin[i] == pin[i - period] }
}
