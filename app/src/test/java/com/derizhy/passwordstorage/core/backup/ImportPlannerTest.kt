package com.derizhy.passwordstorage.core.backup

import com.derizhy.passwordstorage.domain.Entry
import com.derizhy.passwordstorage.domain.SortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportPlannerTest {

    private fun file(vararg entries: ExportEntry, sortMode: SortMode = SortMode.CUSTOM) =
        ExportPayload(sortMode, entries.toList())

    private fun fe(
        service: String,
        username: String? = "u",
        email: String? = null,
        phone: String? = null,
        password: String? = "pw",
        sortOrder: Int = 0,
        createdAt: Long = 1,
        updatedAt: Long = 2,
        pin: String? = null,
    ) = ExportEntry(service, username, email, phone, password, createdAt, updatedAt, sortOrder, pin)

    private fun existing(
        id: Long,
        service: String,
        username: String? = "u",
        email: String? = null,
        phone: String? = null,
        password: String? = "pw",
        pin: String? = null,
    ) = Entry(id, service, username, email, phone, password, 0, 0, sortOrder = id.toInt(), pin = pin)

    // ---- v3 §3: password and/or PIN, format versions 1 and 2 ------------------------------------------

    @Test fun `version 2 imports PIN-only and password-plus-PIN entries`() {
        val plan = ImportPlanner.plan(
            file(fe("Card", password = null, pin = "0042"), fe("Bank", password = " pw ", pin = "123456")),
            emptyList(),
            ImportMode.REPLACE,
            version = 2,
        )
        assertEquals(0, plan.invalid)
        assertEquals(listOf<String?>(null, " pw "), plan.rows.map { it.entry.password })
        assertEquals(listOf<String?>("0042", "123456"), plan.rows.map { it.entry.pin })
    }

    @Test fun `version 2 entries are checked with the v3 validator`() {
        val plan = ImportPlanner.plan(
            file(
                fe("Neither", password = null, pin = null),
                fe("EmptyBoth", password = "", pin = ""),
                fe("BadPin", password = "pw", pin = "12a4"),
                fe("ShortPin", password = null, pin = "123"),
                fe("Ok", password = "", pin = "1234"),
            ),
            emptyList(),
            ImportMode.MERGE,
            version = 2,
        )
        assertEquals(4, plan.invalid)
        assertEquals(listOf("Ok"), plan.rows.map { it.entry.service })
        assertNull(plan.rows.single().entry.password) // "" → null
    }

    @Test fun `version 1 entries need a password and cannot carry a PIN`() {
        val plan = ImportPlanner.plan(
            file(
                fe("NoPassword", password = null),
                fe("WithPin", password = "pw", pin = "1234"),
                fe("Ok", password = "pw"),
            ),
            emptyList(),
            ImportMode.MERGE,
            version = 1,
        )
        assertEquals(2, plan.invalid)
        assertEquals(listOf("Ok"), plan.rows.map { it.entry.service })
        assertNull(plan.rows.single().entry.pin)
    }

    @Test fun `merge duplicates also compare the PIN`() {
        val current = listOf(
            existing(1, "Card", password = null, pin = "0042"),
            existing(2, "Bank", password = "pw", pin = null),
        )
        val payload = file(
            fe("card", password = null, pin = "0042"), // duplicate
            fe("Card", password = null, pin = "042"), // invalid (3 digits)
            fe("Card", password = null, pin = "00420"), // PIN differs → new
            fe("Bank", password = "pw", pin = "1234"), // PIN added → new
            fe("BANK", password = "pw", pin = null), // duplicate
        )
        val plan = ImportPlanner.plan(payload, current, ImportMode.MERGE, version = 2)
        assertEquals(2, plan.duplicates)
        assertEquals(1, plan.invalid)
        assertEquals(listOf<String?>("00420", "1234"), plan.rows.map { it.entry.pin })
    }

    @Test fun `export payload carries the PIN and a null password`() {
        val built = ExportPayloads.build(
            listOf(existing(7, "Card", password = null, pin = "0042"), existing(8, "Bank", pin = "1234")),
            SortMode.CUSTOM,
        )
        assertEquals(listOf<String?>(null, "pw"), built.entries.map { it.password })
        assertEquals(listOf<String?>("0042", "1234"), built.entries.map { it.pin })
        assertEquals(listOf(0, 1), built.entries.map { it.sortOrder })
    }

    // ---- validation -----------------------------------------------------------------------------------

    @Test fun `invalid entries are skipped and counted`() {
        val payload = file(
            fe("Google"),
            fe("", username = "x"), // service required
            fe("NoIdentity", username = null), // needs username/email/phone
            fe("BadMail", username = null, email = "nope"),
            fe("BadPhone", username = null, phone = "12"),
            fe("NoPassword", password = ""),
            fe("x".repeat(65)), // service too long
            fe("Ok", username = null, phone = "+62 812-3456-789"),
        )
        val plan = ImportPlanner.plan(payload, current = emptyList(), mode = ImportMode.MERGE, ExportFormat.VERSION)
        assertEquals(8, plan.found)
        assertEquals(6, plan.invalid)
        assertEquals(0, plan.duplicates)
        assertEquals(listOf("Google", "Ok"), plan.rows.map { it.entry.service })
        // Validator normalization applies: phone spaces/dashes stripped.
        assertEquals("+628123456789", plan.rows[1].entry.phone)
    }

    @Test fun `values are trimmed but the password never is`() {
        val plan = ImportPlanner.plan(file(fe("  Google  ", username = " me ", password = "  pw  ")), emptyList(), ImportMode.MERGE, ExportFormat.VERSION)
        with(plan.rows.single().entry) {
            assertEquals("Google", service)
            assertEquals("me", username)
            assertEquals("  pw  ", password)
        }
    }

    @Test fun `timestamps come from the file`() {
        val row = ImportPlanner.plan(file(fe("A", createdAt = 11, updatedAt = 22)), emptyList(), ImportMode.MERGE, ExportFormat.VERSION).rows.single()
        assertEquals(11, row.createdAt)
        assertEquals(22, row.updatedAt)
    }

    // ---- merge -------------------------------------------------------------------------------------------

    @Test fun `merge skips exact duplicates - service ignoring case, everything else exact`() {
        val current = listOf(
            existing(1, "Google", username = "me", password = "pw1"),
            existing(2, "Bank", username = null, email = "a@b.co", password = "pw2"),
        )
        val payload = file(
            fe("google", username = "me", password = "pw1"), // duplicate (service case differs)
            fe("Google", username = "Me", password = "pw1"), // username case differs → not a duplicate
            fe("Google", username = "me", password = "pw1 "), // password differs → not a duplicate
            fe("Bank", username = null, email = "a@b.co", password = "pw2"), // duplicate
            fe("Bank", username = null, email = "a@b.co", phone = "+6281234567", password = "pw2"), // extra phone → new
        )
        val plan = ImportPlanner.plan(payload, current, ImportMode.MERGE, ExportFormat.VERSION)
        assertEquals(5, plan.found)
        assertEquals(2, plan.duplicates)
        assertEquals(0, plan.invalid)
        assertEquals(3, plan.rows.size)
        assertEquals(listOf("Me", "me", null), plan.rows.map { it.entry.username })
    }

    @Test fun `merge also skips a repeat of an earlier entry in the same file`() {
        val plan = ImportPlanner.plan(file(fe("A"), fe("a"), fe("B")), emptyList(), ImportMode.MERGE, ExportFormat.VERSION)
        assertEquals(1, plan.duplicates)
        assertEquals(listOf("A", "B"), plan.rows.map { it.entry.service })
    }

    @Test fun `duplicates are judged after normalization`() {
        val current = listOf(existing(1, "Shop", username = null, phone = "+628123456789"))
        val plan = ImportPlanner.plan(file(fe(" shop ", username = null, phone = "+62 812-3456-789")), current, ImportMode.MERGE, ExportFormat.VERSION)
        assertEquals(1, plan.duplicates)
        assertEquals(0, plan.rows.size)
    }

    @Test fun `merge keeps file order and does not change the sort mode`() {
        val plan = ImportPlanner.plan(
            file(fe("C", sortOrder = 2), fe("A", sortOrder = 0), fe("B", sortOrder = 1), sortMode = SortMode.ALPHA_DESC),
            emptyList(),
            ImportMode.MERGE, ExportFormat.VERSION,
        )
        assertEquals(listOf("C", "A", "B"), plan.rows.map { it.entry.service })
        assertNull(plan.sortMode)
    }

    // ---- replace -----------------------------------------------------------------------------------------

    @Test fun `replace imports every valid entry, ordered by the file's sortOrder, and applies its sort mode`() {
        val current = listOf(existing(1, "A"), existing(2, "Old"))
        val plan = ImportPlanner.plan(
            file(fe("C", sortOrder = 2), fe("A", sortOrder = 0), fe("A", sortOrder = 1), fe("", sortOrder = 3), sortMode = SortMode.ALPHA_DESC),
            current,
            ImportMode.REPLACE, ExportFormat.VERSION,
        )
        assertEquals(listOf("A", "A", "C"), plan.rows.map { it.entry.service })
        assertEquals(SortMode.ALPHA_DESC, plan.sortMode)
        assertEquals(1, plan.invalid)
        assertEquals(2, plan.replacing)
        assertEquals(3, plan.importing)
    }

    @Test fun `replace keeps file order for equal sortOrder values`() {
        val plan = ImportPlanner.plan(file(fe("Z", sortOrder = 0), fe("Y", sortOrder = 0)), emptyList(), ImportMode.REPLACE, ExportFormat.VERSION)
        assertEquals(listOf("Z", "Y"), plan.rows.map { it.entry.service })
    }

    // ---- preview -------------------------------------------------------------------------------------------

    @Test fun `preview counts match the merge plan`() {
        val current = listOf(existing(1, "A"))
        val payload = file(fe("A"), fe("B"), fe("", username = "x"))
        val preview = ImportPlanner.preview(payload, current, ExportFormat.VERSION)
        assertEquals(ImportPreview(found = 3, duplicates = 1, invalid = 1), preview)
    }

    @Test fun `empty file`() {
        val plan = ImportPlanner.plan(file(), listOf(existing(1, "A")), ImportMode.REPLACE, ExportFormat.VERSION)
        assertEquals(0, plan.importing)
        assertEquals(1, plan.replacing)
    }
}
