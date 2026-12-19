package com.derizhy.passwordstorage.ui.components

/**
 * Holds PIN digits as a CharArray (security.md §2: never a String or TextField). The UI only ever
 * learns how many digits are filled, never which.
 */
internal class PinBuffer(private val length: Int = PIN_LENGTH) {
    private val chars = CharArray(length)
    var count: Int = 0
        private set

    val isFull: Boolean get() = count == length

    /** Appends one digit (0–9). Returns true if the buffer is now full. Ignored when full. */
    fun append(digit: Int): Boolean {
        require(digit in 0..9) { "Not a digit" }
        if (isFull) return true
        chars[count++] = '0' + digit
        return isFull
    }

    fun backspace() {
        if (count == 0) return
        chars[--count] = '\u0000'
    }

    /** Hands out a copy of the full PIN (the caller must wipe it) and wipes the buffer. */
    fun take(): CharArray {
        check(isFull) { "PIN incomplete" }
        val out = chars.copyOf()
        clear()
        return out
    }

    fun clear() {
        chars.fill('\u0000')
        count = 0
    }

    override fun toString(): String = "PinBuffer(count=$count)"

    companion object {
        const val PIN_LENGTH: Int = 8
    }
}
