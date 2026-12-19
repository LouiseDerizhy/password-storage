package com.derizhy.passwordstorage.domain

/**
 * Where an error is shown. IDENTITY is the single message above username/email/phone; SECRET is
 * the single message above password/PIN.
 */
public enum class EntryField { SERVICE, IDENTITY, USERNAME, EMAIL, PHONE, SECRET, PASSWORD, PIN }

/**
 * Error codes, not text: the UI maps each to a string resource (architecture.md bans hardcoded
 * user-facing text, and the domain layer has no access to resources).
 */
public enum class ValidationError {
    SERVICE_REQUIRED, // "Service is required"
    SERVICE_TOO_LONG, // "Max 64 characters"
    IDENTITY_REQUIRED, // "Fill in at least one: username / ID, email, or phone number"
    USERNAME_TOO_LONG, // "Max 128 characters"
    EMAIL_INVALID, // "Invalid email address"
    PHONE_INVALID, // "Invalid phone number"
    SECRET_REQUIRED, // "Fill in at least one: password or PIN"
    PASSWORD_TOO_LONG, // "Max 512 characters"
    PIN_INVALID, // "PIN must be 4–12 digits"
}

/**
 * Normalized values ready to store: trimmed (except password and PIN), blanks → null, phone
 * stripped. At least one of [password] / [pin] is non-null.
 */
public data class ValidatedEntry(
    val service: String,
    val username: String?,
    val email: String?,
    val phone: String?,
    val password: String?,
    val pin: String? = null,
) {
    override fun toString(): String = "ValidatedEntry(service=$service, <redacted>)"
}

public sealed interface ValidationResult {
    public val isValid: Boolean get() = this is Valid

    public data class Valid(val entry: ValidatedEntry) : ValidationResult

    /** At most one error per field. Never empty. */
    public data class Invalid(val errors: Map<EntryField, ValidationError>) : ValidationResult
}
