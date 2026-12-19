package com.derizhy.passwordstorage.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class MonogramTest {
    @Test fun `first letter uppercased, whitespace ignored`() {
        assertEquals("G", monogramOf("google"))
        assertEquals("I", monogramOf("  instagram"))
        assertEquals("", monogramOf("   "))
    }

    @Test fun `surrogate pairs stay whole`() {
        assertEquals("𝔸", monogramOf("𝔸bc")) // 𝔸, outside the BMP
    }

    @Test fun `masked password is always 12 dots`() {
        assertEquals(12, MASKED_PASSWORD.length)
        assertEquals(setOf('•'), MASKED_PASSWORD.toSet())
    }
}
