package com.derizhy.passwordstorage.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** ui-design.md / v3-features.md §1: fixed-length masks that never leak the secret's length. */
class MaskTest {
    @Test fun `password mask is 12 fixed dots`() {
        assertEquals(12, MASKED_PASSWORD.length)
        assertTrue(MASKED_PASSWORD.all { it == '•' })
    }

    @Test fun `PIN mask is 6 fixed dots`() {
        assertEquals(6, MASKED_PIN.length)
        assertTrue(MASKED_PIN.all { it == '•' })
    }

    @Test fun `each secret kind uses its own mask`() {
        assertEquals(MASKED_PASSWORD, SecretKind.PASSWORD.mask)
        assertEquals(MASKED_PIN, SecretKind.PIN.mask)
    }
}
