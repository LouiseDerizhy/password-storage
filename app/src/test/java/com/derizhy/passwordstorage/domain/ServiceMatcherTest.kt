package com.derizhy.passwordstorage.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v4-search.md §1 and §4. */
class ServiceMatcherTest {

    // ---- matches ---------------------------------------------------------------------------------

    @Test fun `case-insensitive`() {
        assertTrue(ServiceMatcher.matches("Google", "google"))
        assertTrue(ServiceMatcher.matches("google", "GOOGLE"))
        assertTrue(ServiceMatcher.matches("GitHub", "gItHuB"))
    }

    @Test fun `accent-insensitive both ways`() {
        assertTrue(ServiceMatcher.matches("Café", "cafe"))
        assertTrue(ServiceMatcher.matches("cafe", "CAFÉ"))
        assertTrue(ServiceMatcher.matches("Crème Brûlée", "creme brulee"))
        assertTrue(ServiceMatcher.matches("Ñandú", "nandu"))
    }

    @Test fun `decomposed accents in the stored name match too`() {
        assertTrue(ServiceMatcher.matches("Café", "café"))
        assertTrue(ServiceMatcher.matches("Café", "café"))
    }

    @Test fun `query is trimmed`() {
        assertTrue(ServiceMatcher.matches("Instagram", "  insta  "))
        assertTrue(ServiceMatcher.matches("Instagram", "\tgram\n"))
    }

    @Test fun `inner spaces of the query are kept`() {
        assertTrue(ServiceMatcher.matches("My Bank", "y b"))
        assertFalse(ServiceMatcher.matches("MyBank", "y b"))
    }

    @Test fun `empty or whitespace-only query matches everything`() {
        listOf("", " ", "   ", "\t\n").forEach { q ->
            assertTrue("'$q'", ServiceMatcher.matches("Google", q))
            assertTrue("'$q'", ServiceMatcher.matches("", q))
        }
    }

    @Test fun `partial match`() {
        assertTrue(ServiceMatcher.matches("Instagram", "gram"))
        assertTrue(ServiceMatcher.matches("Instagram", "stag"))
        assertTrue(ServiceMatcher.matches("Instagram", "Instagram"))
    }

    @Test fun `no match`() {
        assertFalse(ServiceMatcher.matches("Instagram", "facebook"))
        assertFalse(ServiceMatcher.matches("Instagram", "instagrams"))
        assertFalse(ServiceMatcher.matches("Cafe", "café au lait"))
    }

    @Test fun `special characters are literal, not patterns`() {
        assertTrue(ServiceMatcher.matches("a.b (c)", ".b ("))
        assertFalse(ServiceMatcher.matches("axb", "a.b"))
        assertFalse(ServiceMatcher.matches("ab", ".*"))
    }

    // ---- highlightRange --------------------------------------------------------------------------

    @Test fun `highlight of a plain match`() {
        assertEquals(5 until 9, ServiceMatcher.highlightRange("Instagram", "gram"))
        assertEquals(0 until 6, ServiceMatcher.highlightRange("Google", "GOOGLE"))
    }

    @Test fun `highlight covers the first occurrence`() {
        assertEquals(0 until 2, ServiceMatcher.highlightRange("abab", "ab"))
    }

    @Test fun `highlight uses original indices when the query is trimmed`() {
        assertEquals(5 until 9, ServiceMatcher.highlightRange("Instagram", "  gram "))
    }

    @Test fun `highlight across a precomposed accent`() {
        assertEquals(2 until 4, ServiceMatcher.highlightRange("Café", "fe"))
        assertEquals(0 until 4, ServiceMatcher.highlightRange("Café", "cafe"))
        assertEquals(3 until 4, ServiceMatcher.highlightRange("Café", "e"))
    }

    @Test fun `highlight across a decomposed accent includes its combining mark`() {
        // "Cafe" + U+0301: 5 UTF-16 units, 4 folded characters.
        val service = "Café"
        assertEquals(2 until 5, ServiceMatcher.highlightRange(service, "fé"))
        assertEquals(0 until 5, ServiceMatcher.highlightRange(service, "cafe"))
        assertEquals(1 until 3, ServiceMatcher.highlightRange(service, "af"))
    }

    @Test fun `highlight after an accent is not shifted`() {
        // Normalized text is longer than the original before the match; indices must still line up.
        assertEquals(6 until 9, ServiceMatcher.highlightRange("Crème Bank", "ban"))
        assertEquals("Ban", "Crème Bank".substring(6, 9))
    }

    @Test fun `highlight keeps surrogate pairs whole`() {
        val service = "🔒 Vault" // lock emoji, then " Vault"
        assertEquals(3 until 8, ServiceMatcher.highlightRange(service, "vault"))
        assertEquals(0 until 2, ServiceMatcher.highlightRange(service, "🔒"))
    }

    @Test fun `no highlight for blank query or no match`() {
        assertNull(ServiceMatcher.highlightRange("Google", ""))
        assertNull(ServiceMatcher.highlightRange("Google", "   "))
        assertNull(ServiceMatcher.highlightRange("Google", "bank"))
        assertNull(ServiceMatcher.highlightRange("", "a"))
    }

    @Test fun `query that folds to nothing matches all but highlights nothing`() {
        assertTrue(ServiceMatcher.matches("Google", "́"))
        assertNull(ServiceMatcher.highlightRange("Google", "́"))
    }

    @Test fun `highlight never crashes and is always inside the original string`() {
        val services = listOf(
            "Café", "Café", "İstanbul", "Straße", "ǅemal", "ﬁle", "🔒x", "Å̊ngstrom",
            "é́́", "́lead", "ΣΊΣΥΦΟΣ", "", "a",
        )
        val queries = listOf("e", "i", "ss", "ß", "dz", "fi", "x", "a", "σ", "ι", "lead", "stan", "É", "\uD83D")
        for (s in services) for (q in queries) {
            val r = ServiceMatcher.highlightRange(s, q)
            if (r != null) {
                assertTrue("$s/$q -> $r", r.first >= 0 && r.last < s.length && !r.isEmpty())
                assertTrue("$s/$q highlight without a match", ServiceMatcher.matches(s, q))
                // Never splits a surrogate pair.
                assertFalse("$s/$q", Character.isLowSurrogate(s[r.first]))
                assertFalse("$s/$q", Character.isHighSurrogate(s[r.last]))
            }
        }
    }

    @Test fun `every non-blank match has a highlight`() {
        val pairs = listOf("Café" to "fe", "İstanbul" to "istan", "ΣΊΣΥΦΟΣ" to "σι", "Café" to "é", "Instagram" to "a")
        pairs.forEach { (s, q) ->
            assertTrue("$s/$q", ServiceMatcher.matches(s, q))
            assertTrue("$s/$q", ServiceMatcher.highlightRange(s, q) != null)
        }
    }
}
