package com.derizhy.passwordstorage.core.backup

import com.derizhy.passwordstorage.domain.SortMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Export file format (v2-features.md §3; version 2 per v3-features.md §3). The file is JSON:
 *
 *   { "format", "version", "createdAt", "kdf": {...}, "cipher": {...}, "ciphertext" }
 *
 * Everything except `ciphertext` is the header. Its canonical bytes ([canonicalHeader]) are the
 * AES-GCM AAD, so changing any header value makes decryption fail. Field declaration order below IS
 * the canonical key order: never reorder or rename these properties.
 */
public object ExportFormat {
    public const val NAME: String = "password-storage-export"
    /** Written by this app. Version 2 = entries with nullable `password` and a `pin` (v3-features.md §3). */
    public const val VERSION: Int = 2

    /** Oldest version import still reads. Version 1 entries: `password` required, no `pin`. */
    public const val MIN_VERSION: Int = 1
    public const val KDF_ALG: String = "argon2id"
    public const val CIPHER_ALG: String = "AES-256-GCM"

    /** Import refuses anything larger (v2-features.md §4). */
    public const val MAX_FILE_BYTES: Int = 10 * 1024 * 1024

    /**
     * Strict JSON for both the file and the decrypted payload: unknown keys are errors, nulls are
     * written explicitly, output is compact (no whitespace) in declaration order.
     */
    internal val json: Json = Json {
        ignoreUnknownKeys = false
        explicitNulls = true
        encodeDefaults = true
        isLenient = false
        prettyPrint = false
        allowSpecialFloatingPointValues = false
    }

    /** UTF-8 bytes of the header in canonical form: fixed key order, no whitespace. */
    public fun canonicalHeader(header: ExportHeader): ByteArray =
        json.encodeToString(ExportHeader.serializer(), header).encodeToByteArray()
}

@Serializable
public data class KdfSpec(
    val alg: String,
    val memoryKiB: Int,
    val iterations: Int,
    val parallelism: Int,
    /** Base64, 16 bytes. */
    val salt: String,
)

@Serializable
public data class CipherSpec(
    val alg: String,
    /** Base64, 12 bytes. */
    val iv: String,
)

/** The authenticated, unencrypted part of the file. */
@Serializable
public data class ExportHeader(
    val format: String,
    val version: Int,
    val createdAt: Long,
    val kdf: KdfSpec,
    val cipher: CipherSpec,
)

/** The whole file as stored. Not secret: the entries are only inside [ciphertext]. */
@Serializable
internal data class ExportFile(
    val format: String,
    val version: Int,
    val createdAt: Long,
    val kdf: KdfSpec,
    val cipher: CipherSpec,
    /** Base64 of AES-256-GCM(key, payload) with the 128-bit tag appended. */
    val ciphertext: String,
) {
    val header: ExportHeader get() = ExportHeader(format, version, createdAt, kdf, cipher)

    override fun toString(): String = "ExportFile(version=$version, <ciphertext>)"
}

/**
 * One entry in the decrypted payload. No database ids, no device identifiers.
 * [pin] defaults to null so version 1 payloads (which have no `pin` key) still decode under strict JSON;
 * version 2 always writes it (encodeDefaults), null or not.
 */
@Serializable
public data class ExportEntry(
    val service: String,
    val username: String?,
    val email: String?,
    val phone: String?,
    val password: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val sortOrder: Int,
    val pin: String? = null,
) {
    override fun toString(): String = "ExportEntry(<redacted>)"
}

/** The plaintext inside the ciphertext. */
@Serializable
public data class ExportPayload(
    val sortMode: SortMode,
    val entries: List<ExportEntry>,
) {
    override fun toString(): String = "ExportPayload(sortMode=$sortMode, entries=${entries.size})"
}
