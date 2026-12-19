package com.derizhy.passwordstorage.core.backup

import com.derizhy.passwordstorage.core.crypto.Argon2Params
import com.derizhy.passwordstorage.core.crypto.SecretBytes
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import kotlinx.serialization.json.intOrNull
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Why a file could not be read or decrypted. One value per message the user sees. */
public enum class BackupError {
    /** Over [ExportFormat.MAX_FILE_BYTES]. */
    TooLarge,

    /** Not JSON, wrong `format`, unknown/missing fields, bad Base64, unknown algorithms. */
    NotAnExport,

    /** `version` greater than [ExportFormat.VERSION]. */
    NewerVersion,

    /** KDF params / salt / IV outside [KdfBounds]: rejected before any derivation. */
    BadKdfParams,

    /** GCM tag check failed. Deliberately one error for both causes. */
    WrongPassphraseOrDamaged,

    /** This device cannot allocate the memory the file's KDF params need. */
    NotEnoughMemory,
}

public sealed interface ReadResult {
    public data class Parsed(val file: ParsedExport) : ReadResult
    public data class Failed(val error: BackupError) : ReadResult
}

public sealed interface DecryptResult {
    /** [version] is the file's format version, needed to validate its entries ([ImportPlanner]). */
    public data class Success(val payload: ExportPayload, val version: Int) : DecryptResult
    public data class Failed(val error: BackupError) : DecryptResult
}

/** A header that passed format, version and bounds checks, plus the decoded binary fields. Not secret. */
public class ParsedExport internal constructor(
    public val header: ExportHeader,
    internal val salt: ByteArray,
    internal val iv: ByteArray,
    internal val ciphertext: ByteArray,
    internal val params: Argon2Params,
) {
    override fun toString(): String = "ParsedExport(${header.kdf.memoryKiB} KiB, t=${header.kdf.iterations})"
}

/** Import-side sanity bounds (v2-features.md §4): a hostile file must not hang or OOM the device. */
public object KdfBounds {
    public val MEMORY_KIB: IntRange = 8_192..262_144
    public val ITERATIONS: IntRange = 1..10
    public val PARALLELISM: IntRange = 1..4
    public const val SALT_BYTES: Int = 16
    public const val IV_BYTES: Int = 12

    public fun accepts(params: Argon2Params): Boolean =
        params.memoryKiB in MEMORY_KIB && params.iterations in ITERATIONS && params.parallelism in PARALLELISM
}

/** Passphrase → 32-byte key. Production: Argon2id ([Argon2PassphraseKdf]). Does not wipe the passphrase. */
public interface PassphraseKdf {
    /** @throws KdfMemoryException if [params] need more memory than the device can allocate. */
    public fun derive(passphrase: CharArray, salt: ByteArray, params: Argon2Params): SecretBytes
}

public class KdfMemoryException : RuntimeException("Not enough memory for the key derivation")

/**
 * Encrypts and decrypts export files (v2-features.md §3–§4, security.md §6). Streams only: the
 * caller supplies the SAF streams, so there are no temp or cache files.
 *
 *   key        = Argon2id(passphrase UTF-8, salt[16]) → 32 bytes
 *   ciphertext = AES-256-GCM(key, payload JSON), fresh 12-byte IV, AAD = canonical header bytes
 *
 * The export key is a dedicated passphrase: never the PIN, never biometrics. Every passphrase array,
 * key and plaintext buffer is wiped before returning. Blocking and heavy: call from Dispatchers.Default.
 */
public class BackupCrypto(
    private val kdf: PassphraseKdf,
    private val exportParams: List<Argon2Params> = DEFAULT_EXPORT_PARAMS,
    private val random: SecureRandom = SecureRandom(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    init {
        require(exportParams.isNotEmpty() && exportParams.all(KdfBounds::accepts)) { "Export params outside import bounds" }
    }

    /**
     * Writes an encrypted export of [payload] to [out]. Wipes [passphrase].
     * Nothing is written unless encryption succeeded.
     *
     * @throws IllegalArgumentException if the passphrase is shorter than [MIN_PASSPHRASE_LENGTH].
     * @throws KdfMemoryException if no param set in [exportParams] can be allocated.
     */
    @OptIn(ExperimentalSerializationApi::class)
    public fun export(payload: ExportPayload, passphrase: CharArray, out: OutputStream): ExportHeader {
        try {
            require(passphrase.size >= MIN_PASSPHRASE_LENGTH) { "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters" }
            val salt = ByteArray(KdfBounds.SALT_BYTES).also(random::nextBytes)
            val (params, key) = deriveForExport(passphrase, salt)
            key.use {
                val iv = ByteArray(KdfBounds.IV_BYTES).also(random::nextBytes)
                val header = ExportHeader(
                    format = ExportFormat.NAME,
                    version = ExportFormat.VERSION,
                    createdAt = clock(),
                    kdf = KdfSpec(ExportFormat.KDF_ALG, params.memoryKiB, params.iterations, params.parallelism, b64(salt)),
                    cipher = CipherSpec(ExportFormat.CIPHER_ALG, b64(iv)),
                )
                val plain = WipingByteArrayOutputStream()
                val ciphertext = try {
                    ExportFormat.json.encodeToStream(ExportPayload.serializer(), payload, plain)
                    gcm(Cipher.ENCRYPT_MODE, key, iv, header).doFinal(plain.buffer(), 0, plain.size())
                } finally {
                    plain.wipe()
                }
                val file = ExportFile(header.format, header.version, header.createdAt, header.kdf, header.cipher, b64(ciphertext))
                out.write(ExportFormat.json.encodeToString(ExportFile.serializer(), file).encodeToByteArray())
                out.flush()
                return header
            }
        } finally {
            passphrase.fill('\u0000')
        }
    }

    /**
     * Reads at most [ExportFormat.MAX_FILE_BYTES] and checks format, version, algorithms and KDF
     * bounds. No key derivation happens here, so a hostile file is rejected cheaply.
     */
    public fun read(input: InputStream): ReadResult {
        val bytes = readCapped(input) ?: return ReadResult.Failed(BackupError.TooLarge)
        val root = try {
            ExportFormat.json.parseToJsonElement(bytes.decodeToString()) as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: return ReadResult.Failed(BackupError.NotAnExport)

        // Format and version first, leniently: a newer file may have fields this version rejects.
        val format = (root["format"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (format != ExportFormat.NAME) return ReadResult.Failed(BackupError.NotAnExport)
        val version = (root["version"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            ?: return ReadResult.Failed(BackupError.NotAnExport)
        if (version > ExportFormat.VERSION) return ReadResult.Failed(BackupError.NewerVersion)
        if (version < ExportFormat.MIN_VERSION) return ReadResult.Failed(BackupError.NotAnExport)

        val file = try {
            ExportFormat.json.decodeFromJsonElement(ExportFile.serializer(), root)
        } catch (e: SerializationException) {
            return ReadResult.Failed(BackupError.NotAnExport)
        } catch (e: IllegalArgumentException) {
            return ReadResult.Failed(BackupError.NotAnExport)
        }
        if (file.kdf.alg != ExportFormat.KDF_ALG || file.cipher.alg != ExportFormat.CIPHER_ALG) {
            return ReadResult.Failed(BackupError.NotAnExport)
        }

        val params = Argon2Params(file.kdf.memoryKiB, file.kdf.iterations, file.kdf.parallelism)
        if (!KdfBounds.accepts(params)) return ReadResult.Failed(BackupError.BadKdfParams)
        val salt = unb64(file.kdf.salt) ?: return ReadResult.Failed(BackupError.NotAnExport)
        val iv = unb64(file.cipher.iv) ?: return ReadResult.Failed(BackupError.NotAnExport)
        if (salt.size != KdfBounds.SALT_BYTES || iv.size != KdfBounds.IV_BYTES) {
            return ReadResult.Failed(BackupError.BadKdfParams)
        }
        val ciphertext = unb64(file.ciphertext) ?: return ReadResult.Failed(BackupError.NotAnExport)
        if (ciphertext.size < TAG_BITS / 8) return ReadResult.Failed(BackupError.NotAnExport)

        return ReadResult.Parsed(ParsedExport(file.header, salt, iv, ciphertext, params))
    }

    /** Derives the key with the file's params and decrypts. Wipes [passphrase], the key and the plaintext. */
    @OptIn(ExperimentalSerializationApi::class)
    public fun decrypt(file: ParsedExport, passphrase: CharArray): DecryptResult {
        try {
            val key = try {
                kdf.derive(passphrase, file.salt, file.params)
            } catch (e: KdfMemoryException) {
                return DecryptResult.Failed(BackupError.NotEnoughMemory)
            }
            key.use {
                val plain = try {
                    gcm(Cipher.DECRYPT_MODE, key, file.iv, file.header).doFinal(file.ciphertext)
                } catch (e: GeneralSecurityException) {
                    // AEADBadTagException: wrong passphrase, or any byte of header/ciphertext changed.
                    return DecryptResult.Failed(BackupError.WrongPassphraseOrDamaged)
                }
                try {
                    val payload = ExportFormat.json.decodeFromStream(ExportPayload.serializer(), ByteArrayInputStream(plain))
                    return DecryptResult.Success(payload, file.header.version)
                } catch (e: SerializationException) {
                    return DecryptResult.Failed(BackupError.NotAnExport)
                } catch (e: IllegalArgumentException) {
                    return DecryptResult.Failed(BackupError.NotAnExport)
                } finally {
                    plain.fill(0)
                }
            }
        } finally {
            passphrase.fill('\u0000')
        }
    }

    /** First param set that fits in memory (128 MiB/t=4, else 64 MiB/t=6). */
    private fun deriveForExport(passphrase: CharArray, salt: ByteArray): Pair<Argon2Params, SecretBytes> {
        for (params in exportParams) {
            try {
                return params to kdf.derive(passphrase, salt, params)
            } catch (e: KdfMemoryException) {
                // Try the next, lighter set; its params are what the header will record.
            }
        }
        throw KdfMemoryException()
    }

    private fun gcm(mode: Int, key: SecretBytes, iv: ByteArray, header: ExportHeader): Cipher =
        Cipher.getInstance(TRANSFORM).apply {
            init(mode, SecretKeySpec(key.bytes(), "AES"), GCMParameterSpec(TAG_BITS, iv))
            updateAAD(ExportFormat.canonicalHeader(header))
        }

    /** Null if the stream holds more than [ExportFormat.MAX_FILE_BYTES]. */
    private fun readCapped(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) return out.toByteArray()
            out.write(chunk, 0, n)
            if (out.size() > ExportFormat.MAX_FILE_BYTES) return null
        }
    }

    public companion object {
        public const val MIN_PASSPHRASE_LENGTH: Int = 12

        /** Heavier than unlock: a one-time operation (security.md §6). */
        public val DEFAULT_EXPORT_PARAMS: List<Argon2Params> = listOf(
            Argon2Params(memoryKiB = 131_072, iterations = 4, parallelism = 1),
            Argon2Params(memoryKiB = 65_536, iterations = 6, parallelism = 1),
        )

        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128

        private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

        private fun unb64(text: String): ByteArray? = try {
            Base64.getDecoder().decode(text)
        } catch (e: IllegalArgumentException) {
            null
        }
    }
}

/**
 * Growable byte buffer that zeroes every buffer it outgrows and, on [wipe], its current one, so the
 * serialized plaintext never lingers in discarded arrays (unlike ByteArrayOutputStream).
 */
internal class WipingByteArrayOutputStream(initial: Int = 8 * 1024) : OutputStream() {
    private var buf = ByteArray(initial)
    private var count = 0

    override fun write(b: Int) {
        ensure(count + 1)
        buf[count++] = b.toByte()
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        ensure(count + len)
        System.arraycopy(b, off, buf, count, len)
        count += len
    }

    fun buffer(): ByteArray = buf

    fun size(): Int = count

    fun wipe() {
        buf.fill(0)
        count = 0
    }

    private fun ensure(capacity: Int) {
        if (capacity <= buf.size) return
        val bigger = buf.copyOf(maxOf(capacity, buf.size * 2))
        buf.fill(0)
        buf = bigger
    }
}
