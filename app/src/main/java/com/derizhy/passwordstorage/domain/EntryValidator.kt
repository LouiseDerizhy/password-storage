package com.derizhy.passwordstorage.domain

/**
 * Pure-Kotlin validator for data-and-validation.md. JVM-testable (no android.* imports).
 *
 * - Every field is trimmed before validation EXCEPT the password and PIN, which are never trimmed
 *   or changed (an empty one becomes null). At least one of them must be filled (v3-features.md §1).
 * - Lengths are counted in Unicode code points, so an emoji counts as one character.
 */
public object EntryValidator {
    public const val SERVICE_MAX: Int = 64
    public const val USERNAME_MAX: Int = 128
    public const val PASSWORD_MAX: Int = 512
    public const val PHONE_MIN_DIGITS: Int = 7
    public const val PHONE_MAX_DIGITS: Int = 15
    public const val PIN_MIN_DIGITS: Int = 4
    public const val PIN_MAX_DIGITS: Int = 12

    /** Equivalent of android.util.Patterns.EMAIL_ADDRESS (full match). */
    private val EMAIL = Regex(
        "[a-zA-Z0-9+._%\\-]{1,256}" +
            "@" +
            "[a-zA-Z0-9][a-zA-Z0-9\\-]{0,64}" +
            "(\\.[a-zA-Z0-9][a-zA-Z0-9\\-]{0,25})+",
    )

    /** After stripping spaces and dashes: optional leading +, then 7–15 ASCII digits. */
    private val PHONE = Regex("\\+?[0-9]{$PHONE_MIN_DIGITS,$PHONE_MAX_DIGITS}")

    /** ASCII digits only ([0-9], not \d, which would also accept other scripts' digits). */
    private val PIN = Regex("[0-9]{$PIN_MIN_DIGITS,$PIN_MAX_DIGITS}")

    public fun validate(draft: EntryDraft): ValidationResult {
        val errors = LinkedHashMap<EntryField, ValidationError>()

        val service = draft.service.trim()
        when {
            service.isEmpty() -> errors[EntryField.SERVICE] = ValidationError.SERVICE_REQUIRED
            service.charCount() > SERVICE_MAX -> errors[EntryField.SERVICE] = ValidationError.SERVICE_TOO_LONG
        }

        val username = draft.username.trim().ifEmpty { null }
        val email = draft.email.trim().ifEmpty { null }
        val phoneInput = draft.phone.trim().ifEmpty { null }

        if (username == null && email == null && phoneInput == null) {
            errors[EntryField.IDENTITY] = ValidationError.IDENTITY_REQUIRED
        }

        if (username != null && username.charCount() > USERNAME_MAX) {
            errors[EntryField.USERNAME] = ValidationError.USERNAME_TOO_LONG
        }

        if (email != null && !EMAIL.matches(email)) {
            errors[EntryField.EMAIL] = ValidationError.EMAIL_INVALID
        }

        val phone = phoneInput?.let(::normalizePhone)
        if (phoneInput != null && phone == null) {
            errors[EntryField.PHONE] = ValidationError.PHONE_INVALID
        }

        val password = draft.password.ifEmpty { null } // never trimmed
        val pin = draft.pin.ifEmpty { null } // never trimmed
        if (password == null && pin == null) {
            errors[EntryField.SECRET] = ValidationError.SECRET_REQUIRED
        }
        if (password != null && password.charCount() > PASSWORD_MAX) {
            errors[EntryField.PASSWORD] = ValidationError.PASSWORD_TOO_LONG
        }
        if (pin != null && !PIN.matches(pin)) {
            errors[EntryField.PIN] = ValidationError.PIN_INVALID
        }

        return if (errors.isEmpty()) {
            ValidationResult.Valid(ValidatedEntry(service, username, email, phone, password, pin))
        } else {
            ValidationResult.Invalid(errors)
        }
    }

    /** Strips spaces and dashes; returns null if the result is not a valid phone number. */
    private fun normalizePhone(trimmed: String): String? {
        val stripped = trimmed.filterNot { it == ' ' || it == '-' }
        return stripped.takeIf { PHONE.matches(it) }
    }

    private fun String.charCount(): Int = codePointCount(0, length)
}
