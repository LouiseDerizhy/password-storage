package com.derizhy.passwordstorage.domain

import java.text.Normalizer
import java.util.Locale

/**
 * Search by service name (v4-search.md §1). Pure Kotlin, JVM-testable.
 *
 * Both sides are folded the same way: each code point is lowercased ([Locale.ROOT]), decomposed
 * (NFD) and stripped of combining marks, so "cafe" finds "Café" and "CAFÉ" finds "cafe". The query is
 * trimmed; a blank query matches everything. Matching is a plain substring test: no patterns.
 *
 * Folding is done code point by code point, remembering which original code point each folded char
 * came from, so a match can be mapped back to exact indices in the original string for highlighting
 * even when folding changes the length (precomposed vs decomposed accents, "İ", emoji).
 */
public object ServiceMatcher {

    private val COMBINING_MARKS = Regex("\\p{M}+")

    public fun matches(service: String, query: String): Boolean {
        val q = fold(query.trim()).text
        return q.isEmpty() || fold(service).text.contains(q)
    }

    /**
     * The first match of [query] in [service] as UTF-16 indices into [service] (`start until end`),
     * widened to whole code points and any combining marks that follow, or null when the query is blank, folds to nothing, does not
     * match, or the mapping would fall outside the string.
     */
    public fun highlightRange(service: String, query: String): IntRange? {
        val q = fold(query.trim()).text
        if (q.isEmpty()) return null
        val folded = fold(service)
        val at = folded.text.indexOf(q)
        if (at < 0) return null
        val start = folded.origin[at].first
        var end = folded.origin[at + q.length - 1].last + 1
        // Take along trailing code points that fold to nothing (combining marks), so a decomposed
        // "e" + U+0301 is highlighted as one character, never split.
        while (end < service.length) {
            val cp = service.codePointAt(end)
            if (foldCodePoint(String(Character.toChars(cp))).isNotEmpty()) break
            end += Character.charCount(cp)
        }
        return if (start in 0 until end && end <= service.length) start until end else null
    }

    /** [origin] has one entry per char of [text]: the UTF-16 range of the original code point. */
    private class Folded(val text: String, val origin: List<IntRange>)

    private fun fold(s: String): Folded {
        val text = StringBuilder(s.length)
        val origin = ArrayList<IntRange>(s.length)
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val next = i + Character.charCount(cp)
            val piece = foldCodePoint(String(Character.toChars(cp)))
            text.append(piece)
            repeat(piece.length) { origin += i until next }
            i = next
        }
        return Folded(text.toString(), origin)
    }

    private fun foldCodePoint(cp: String): String =
        Normalizer.normalize(cp.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(COMBINING_MARKS, "")
}
