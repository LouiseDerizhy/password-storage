package com.derizhy.passwordstorage.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeakPinValidatorTest {

    private fun weak(pin: String) = WeakPinValidator.isWeak(pin.toCharArray())

    @Test fun `all digits identical`() {
        (0..9).forEach { d -> assertTrue("$d×8", weak(d.toString().repeat(8))) }
    }

    @Test fun `strictly ascending sequences`() {
        listOf("01234567", "12345678", "23456789").forEach { assertTrue(it, weak(it)) }
    }

    @Test fun `strictly descending sequences`() {
        listOf("98765432", "87654321", "76543210").forEach { assertTrue(it, weak(it)) }
    }

    @Test fun `sequences that wrap around past 9 or 0`() {
        listOf("34567890", "78901234", "90123456", "10987654", "32109876").forEach { assertTrue(it, weak(it)) }
    }

    @Test fun `repeated 2-digit patterns`() {
        listOf("12121212", "90909090", "07070707").forEach { assertTrue(it, weak(it)) }
    }

    @Test fun `repeated 4-digit patterns`() {
        listOf("12341234", "19841984", "00010001", "00110011", "73917391").forEach { assertTrue(it, weak(it)) }
    }

    @Test fun `valid PINs pass`() {
        listOf(
            "20481024", "24681357", "11223344", "73915820", "12345687", "12121213",
            "12341235", "00112233", "13572468", "86420975",
        ).forEach { assertFalse(it, weak(it)) }
    }

    @Test fun `does not modify the input`() {
        val pin = "12345678".toCharArray()
        WeakPinValidator.isWeak(pin)
        assertTrue(pin.contentEquals("12345678".toCharArray()))
    }

    @Test fun `non-digit or empty input is not judged weak (format is checked elsewhere)`() {
        assertFalse(weak(""))
        assertFalse(weak("abcdefgh"))
    }
}
