package com.derizhy.passwordstorage.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryValidatorTest {

    // ---- helpers ---------------------------------------------------------------------------

    private fun draft(
        service: String = "Google",
        username: String = "",
        email: String = "",
        phone: String = "",
        password: String = "secret",
        pin: String = "",
    ) = EntryDraft(service, username, email, phone, password, pin)

    private fun valid(d: EntryDraft): ValidatedEntry = when (val r = EntryValidator.validate(d)) {
        is ValidationResult.Valid -> r.entry
        is ValidationResult.Invalid -> throw AssertionError("Expected valid, got ${r.errors}")
    }

    private fun errors(d: EntryDraft): Map<EntryField, ValidationError> =
        when (val r = EntryValidator.validate(d)) {
            is ValidationResult.Invalid -> r.errors
            is ValidationResult.Valid -> throw AssertionError("Expected invalid, got valid")
        }

    private fun assertOnlyError(d: EntryDraft, field: EntryField, error: ValidationError) {
        assertEquals(mapOf(field to error), errors(d))
    }

    private fun assertNoErrorFor(d: EntryDraft, field: EntryField) {
        val r = EntryValidator.validate(d)
        if (r is ValidationResult.Invalid) assertFalse("unexpected $field error", field in r.errors)
    }

    private fun str(n: Int, c: Char = 'a') = c.toString().repeat(n)

    // ---- happy path ------------------------------------------------------------------------

    @Test fun `minimal valid entry with username`() {
        val e = valid(draft(username = "nikola"))
        assertEquals("Google", e.service)
        assertEquals("nikola", e.username)
        assertNull(e.email)
        assertNull(e.phone)
        assertEquals("secret", e.password)
    }

    @Test fun `all fields filled is valid and trimmed`() {
        val e = valid(
            draft(
                service = "  Google  ",
                username = "  nikola ",
                email = " a@b.co ",
                phone = " +62 812-3456-7890 ",
                password = "pw",
            ),
        )
        assertEquals("Google", e.service)
        assertEquals("nikola", e.username)
        assertEquals("a@b.co", e.email)
        assertEquals("+6281234567890", e.phone)
    }

    // ---- service -----------------------------------------------------------------------------

    @Test fun `service empty is required`() =
        assertOnlyError(draft(service = "", username = "u"), EntryField.SERVICE, ValidationError.SERVICE_REQUIRED)

    @Test fun `service whitespace-only is required`() =
        assertOnlyError(draft(service = " \t\n ", username = "u"), EntryField.SERVICE, ValidationError.SERVICE_REQUIRED)

    @Test fun `service exactly 64 chars is valid`() {
        assertEquals(str(64), valid(draft(service = str(64), username = "u")).service)
    }

    @Test fun `service 65 chars is too long`() =
        assertOnlyError(draft(service = str(65), username = "u"), EntryField.SERVICE, ValidationError.SERVICE_TOO_LONG)

    @Test fun `service length is measured after trimming`() {
        assertEquals(str(64), valid(draft(service = "   ${str(64)}   ", username = "u")).service)
    }

    @Test fun `service length counts emoji as one character`() {
        val s = "🔑".repeat(64) // 64 x key emoji = 128 UTF-16 units
        assertEquals(s, valid(draft(service = s, username = "u")).service)
        assertOnlyError(
            draft(service = s + "🔑", username = "u"),
            EntryField.SERVICE,
            ValidationError.SERVICE_TOO_LONG,
        )
    }

    // ---- identity (at least one of username / email / phone) ---------------------------------

    @Test fun `all three identity fields empty`() =
        assertOnlyError(draft(), EntryField.IDENTITY, ValidationError.IDENTITY_REQUIRED)

    @Test fun `all three identity fields whitespace-only`() =
        assertOnlyError(
            draft(username = "   ", email = "\t", phone = "  "),
            EntryField.IDENTITY,
            ValidationError.IDENTITY_REQUIRED,
        )

    @Test fun `identity error is reported once, not per field`() {
        val e = errors(draft(username = " ", email = " ", phone = " "))
        assertEquals(1, e.size)
        assertFalse(EntryField.USERNAME in e)
        assertFalse(EntryField.EMAIL in e)
        assertFalse(EntryField.PHONE in e)
    }

    @Test fun `email alone satisfies identity`() {
        val e = valid(draft(email = "a@b.co"))
        assertNull(e.username)
        assertNull(e.phone)
    }

    @Test fun `phone alone satisfies identity`() {
        assertEquals("1234567", valid(draft(phone = "1234567")).phone)
    }

    @Test fun `filled but invalid email satisfies identity and reports email error only`() =
        assertOnlyError(draft(email = "nope"), EntryField.EMAIL, ValidationError.EMAIL_INVALID)

    @Test fun `whitespace-only optional fields are stored as null, never empty`() {
        val e = valid(draft(username = "u", email = "   ", phone = "  "))
        assertNull(e.email)
        assertNull(e.phone)
        val e2 = valid(draft(username = "  ", email = "a@b.co"))
        assertNull(e2.username)
    }

    // ---- username ----------------------------------------------------------------------------

    @Test fun `username exactly 128 chars is valid`() {
        assertEquals(str(128), valid(draft(username = str(128))).username)
    }

    @Test fun `username 129 chars is too long`() =
        assertOnlyError(draft(username = str(129)), EntryField.USERNAME, ValidationError.USERNAME_TOO_LONG)

    @Test fun `username length is measured after trimming`() {
        assertEquals(str(128), valid(draft(username = "  ${str(128)}  ")).username)
    }

    // ---- email -------------------------------------------------------------------------------

    @Test fun `valid email formats`() {
        listOf(
            "a@b.co",
            "first.last@example.com",
            "user+tag@sub.example.org",
            "under_score%x-y@my-domain.io",
            "UPPER@EXAMPLE.COM",
            "123@456.78",
        ).forEach { assertEquals(it, valid(draft(email = it)).email) }
    }

    @Test fun `invalid email formats`() {
        listOf(
            "plain",
            "@example.com",
            "user@",
            "user@example",
            "user@@example.com",
            "user name@example.com",
            "user@exa mple.com",
            "user@.example.com",
            "user@-example.com",
            "user@example..com",
            "user@example.com.",
            "üser@example.com",
        ).forEach {
            assertEquals("for '$it'", mapOf(EntryField.EMAIL to ValidationError.EMAIL_INVALID), errors(draft(email = it)))
        }
    }

    @Test fun `email is trimmed before validation`() {
        assertEquals("a@b.co", valid(draft(email = "   a@b.co\t")).email)
    }

    // ---- phone -------------------------------------------------------------------------------

    @Test fun `phone with spaces and dashes is stripped before storing`() {
        assertEquals("08123456789", valid(draft(phone = "0812 345-6789")).phone)
    }

    @Test fun `phone with +62 country code keeps the plus`() {
        assertEquals("+6281234567890", valid(draft(phone = "+62 812-3456-7890")).phone)
    }

    @Test fun `phone with plus followed by space`() {
        assertEquals("+6281234567", valid(draft(phone = "+ 62 812 34567")).phone)
    }

    @Test fun `phone digit count boundaries 7 and 15`() {
        assertEquals("1234567", valid(draft(phone = "1234567")).phone)
        assertEquals("+123456789012345", valid(draft(phone = "+123456789012345")).phone)
        assertEquals("123456789012345", valid(draft(phone = "123-456-789-012-345")).phone)
    }

    @Test fun `phone with 6 digits is invalid`() =
        assertOnlyError(draft(phone = "123-456"), EntryField.PHONE, ValidationError.PHONE_INVALID)

    @Test fun `phone with 16 digits is invalid`() =
        assertOnlyError(draft(phone = "+1234567890123456"), EntryField.PHONE, ValidationError.PHONE_INVALID)

    @Test fun `plus does not count as a digit`() =
        assertOnlyError(draft(phone = "+123456"), EntryField.PHONE, ValidationError.PHONE_INVALID)

    @Test fun `invalid phone formats`() {
        listOf(
            "++6281234567",      // double plus
            "62+81234567",       // plus not leading
            "(021) 1234567",     // parentheses not allowed
            "0812.345.6789",     // dots not allowed
            "0812345678a",       // letters
            "---- ----",         // separators only
            "+",                 // plus only
            "0812\t3456789",     // tab is not an allowed separator
            "٠١٢٣٤٥٦٧٨",         // non-ASCII digits
        ).forEach {
            assertEquals("for '$it'", mapOf(EntryField.PHONE to ValidationError.PHONE_INVALID), errors(draft(phone = it)))
        }
    }

    // ---- password ----------------------------------------------------------------------------

    @Test fun `password empty is stored as null when a PIN is filled`() {
        val e = valid(draft(username = "u", password = "", pin = "1234"))
        assertNull(e.password)
        assertEquals("1234", e.pin)
    }

    @Test fun `password leading and trailing spaces are preserved exactly`() {
        assertEquals("  pa ss  ", valid(draft(username = "u", password = "  pa ss  ")).password)
    }

    @Test fun `password whitespace-only is accepted unchanged (not empty, never trimmed)`() {
        assertEquals("   ", valid(draft(username = "u", password = "   ")).password)
    }

    @Test fun `password tabs and newlines are preserved`() {
        assertEquals("\tpw\n", valid(draft(username = "u", password = "\tpw\n")).password)
    }

    @Test fun `password exactly 512 chars is valid`() {
        assertEquals(str(512, 'x'), valid(draft(username = "u", password = str(512, 'x'))).password)
    }

    @Test fun `password 513 chars is too long`() =
        assertOnlyError(draft(username = "u", password = str(513, 'x')), EntryField.PASSWORD, ValidationError.PASSWORD_TOO_LONG)

    @Test fun `password with spaces counts spaces toward the max`() =
        assertOnlyError(
            draft(username = "u", password = " " + str(512, 'x')),
            EntryField.PASSWORD,
            ValidationError.PASSWORD_TOO_LONG,
        )

    // ---- secret: password and/or PIN (v3-features.md §1) -------------------------------------

    @Test fun `password only is valid and pin is null`() {
        val e = valid(draft(username = "u", password = "pw", pin = ""))
        assertEquals("pw", e.password)
        assertNull(e.pin)
    }

    @Test fun `PIN only is valid`() {
        val e = valid(draft(username = "u", password = "", pin = "123456"))
        assertNull(e.password)
        assertEquals("123456", e.pin)
    }

    @Test fun `password and PIN both filled is valid`() {
        val e = valid(draft(username = "u", password = "pw", pin = "9876"))
        assertEquals("pw", e.password)
        assertEquals("9876", e.pin)
    }

    @Test fun `neither password nor PIN is one shared error`() =
        assertOnlyError(draft(username = "u", password = "", pin = ""), EntryField.SECRET, ValidationError.SECRET_REQUIRED)

    @Test fun `PIN 3 digits is invalid`() =
        assertOnlyError(draft(username = "u", pin = "123"), EntryField.PIN, ValidationError.PIN_INVALID)

    @Test fun `PIN 4 digits is valid`() {
        assertEquals("1234", valid(draft(username = "u", password = "", pin = "1234")).pin)
    }

    @Test fun `PIN 12 digits is valid`() {
        assertEquals("123456789012", valid(draft(username = "u", password = "", pin = "123456789012")).pin)
    }

    @Test fun `PIN 13 digits is invalid`() =
        assertOnlyError(draft(username = "u", pin = "1234567890123"), EntryField.PIN, ValidationError.PIN_INVALID)

    @Test fun `PIN with letters is invalid`() =
        assertOnlyError(draft(username = "u", pin = "12a4"), EntryField.PIN, ValidationError.PIN_INVALID)

    @Test fun `PIN with spaces is invalid and never trimmed`() {
        listOf(" 1234", "1234 ", "12 34", "    ").forEach {
            assertEquals("for '$it'", mapOf(EntryField.PIN to ValidationError.PIN_INVALID), errors(draft(username = "u", pin = it)))
        }
    }

    @Test fun `PIN with other characters or non-ASCII digits is invalid`() {
        listOf("12-34", "+1234", "1234.", "١٢٣٤", "１２３４").forEach {
            assertEquals("for '$it'", mapOf(EntryField.PIN to ValidationError.PIN_INVALID), errors(draft(username = "u", pin = it)))
        }
    }

    @Test fun `PIN leading zeros are preserved`() {
        assertEquals("0042", valid(draft(username = "u", password = "", pin = "0042")).pin)
    }

    @Test fun `invalid PIN alone satisfies the secret rule and reports only the PIN error`() =
        assertOnlyError(draft(username = "u", password = "", pin = "12"), EntryField.PIN, ValidationError.PIN_INVALID)

    @Test fun `password too long is reported even when a PIN is valid`() =
        assertOnlyError(
            draft(username = "u", password = str(513, 'x'), pin = "1234"),
            EntryField.PASSWORD,
            ValidationError.PASSWORD_TOO_LONG,
        )

    // ---- multiple errors ---------------------------------------------------------------------

    @Test fun `all errors are reported together`() {
        val e = errors(draft(service = " ", password = ""))
        assertEquals(
            mapOf(
                EntryField.SERVICE to ValidationError.SERVICE_REQUIRED,
                EntryField.IDENTITY to ValidationError.IDENTITY_REQUIRED,
                EntryField.SECRET to ValidationError.SECRET_REQUIRED,
            ),
            e,
        )
    }

    @Test fun `field errors combine`() {
        val e = errors(
            draft(service = str(65), username = str(129), email = "x", phone = "1", password = str(513), pin = "1"),
        )
        assertEquals(
            mapOf(
                EntryField.SERVICE to ValidationError.SERVICE_TOO_LONG,
                EntryField.USERNAME to ValidationError.USERNAME_TOO_LONG,
                EntryField.EMAIL to ValidationError.EMAIL_INVALID,
                EntryField.PHONE to ValidationError.PHONE_INVALID,
                EntryField.PASSWORD to ValidationError.PASSWORD_TOO_LONG,
                EntryField.PIN to ValidationError.PIN_INVALID,
            ),
            e,
        )
    }

    @Test fun `isValid helper agrees with result`() {
        assertTrue(EntryValidator.validate(draft(username = "u")).isValid)
        assertFalse(EntryValidator.validate(draft()).isValid)
        assertNoErrorFor(draft(username = "u"), EntryField.PASSWORD)
    }

    // ---- secrets never leak through toString -------------------------------------------------

    @Test fun `toString never contains the password or PIN`() {
        val pw = "hunter2-SECRET"
        val pin = "73915624"
        val d = draft(username = "u", password = pw, pin = pin)
        val v = valid(d)
        val entry = Entry(1, "Google", "u", null, null, pw, 0L, 0L, pin = pin)
        listOf(d.toString(), v.toString(), entry.toString(), EntryValidator.validate(d).toString()).forEach {
            assertFalse("leaked in: $it", it.contains(pw))
            assertFalse("leaked in: $it", it.contains(pin))
        }
    }
}
