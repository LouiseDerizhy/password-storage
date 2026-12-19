package com.derizhy.passwordstorage.core.backup

import com.derizhy.passwordstorage.core.crypto.Argon2Params
import com.derizhy.passwordstorage.domain.SortMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Base64

class BackupCryptoTest {

    private val kdf = TestKdf()
    private val crypto = BackupCrypto(kdf, clock = { 1_765_650_000_000 })
    private val passphrase = "correct horse battery"

    private val payload = ExportPayload(
        sortMode = SortMode.CUSTOM,
        entries = listOf(
            ExportEntry("Google", null, "a@b.com", null, "  p@ss  ", 1, 2, 0),
            ExportEntry("Bank", "acct", null, "+6281234567", "s3cret", 3, 4, 1),
            ExportEntry("Card", "card", null, null, null, 5, 6, 2, pin = "0042"),
            ExportEntry("Safe", "me", null, null, "both", 7, 8, 3, pin = "123456789012"),
        ),
    )

    private fun exportBytes(p: ExportPayload = payload, pass: String = passphrase): ByteArray =
        ByteArrayOutputStream().also { crypto.export(p, pass.toCharArray(), it) }.toByteArray()

    private fun read(bytes: ByteArray): ReadResult = crypto.read(ByteArrayInputStream(bytes))

    private fun parsed(bytes: ByteArray): ParsedExport = when (val r = read(bytes)) {
        is ReadResult.Parsed -> r.file
        is ReadResult.Failed -> throw AssertionError("expected Parsed, got ${r.error}")
    }

    private fun decrypt(bytes: ByteArray, pass: String = passphrase): DecryptResult =
        crypto.decrypt(parsed(bytes), pass.toCharArray())

    private fun readError(bytes: ByteArray): BackupError = when (val r = read(bytes)) {
        is ReadResult.Failed -> r.error
        is ReadResult.Parsed -> throw AssertionError("expected Failed")
    }

    private fun decryptError(bytes: ByteArray, pass: String = passphrase): BackupError =
        when (val r = decrypt(bytes, pass)) {
            is DecryptResult.Failed -> r.error
            is DecryptResult.Success -> throw AssertionError("expected Failed")
        }

    /** Rewrites one field of the file JSON (optionally inside "kdf"/"cipher") and re-serializes it. */
    private fun ByteArray.withField(path: String, value: JsonPrimitive): ByteArray {
        val root = Json.parseToJsonElement(decodeToString()).jsonObject.toMutableMap()
        val parts = path.split('.')
        if (parts.size == 1) {
            root[parts[0]] = value
        } else {
            val inner = root.getValue(parts[0]).jsonObject.toMutableMap()
            inner[parts[1]] = value
            root[parts[0]] = JsonObject(inner)
        }
        return JsonObject(root).toString().encodeToByteArray()
    }

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

    // ---- round trip --------------------------------------------------------------------------------

    @Test fun `export then decrypt returns the identical payload`() {
        val r = decrypt(exportBytes())
        assertTrue("got $r", r is DecryptResult.Success)
        assertEquals(payload, (r as DecryptResult.Success).payload)
        assertEquals(2, r.version)
    }

    @Test fun `header carries format, version, time and the params actually used`() {
        val header = parsed(exportBytes()).header
        assertEquals(ExportFormat.NAME, header.format)
        assertEquals(2, header.version)
        assertEquals(1_765_650_000_000, header.createdAt)
        assertEquals("argon2id", header.kdf.alg)
        assertEquals(131_072, header.kdf.memoryKiB)
        assertEquals(4, header.kdf.iterations)
        assertEquals(1, header.kdf.parallelism)
        assertEquals("AES-256-GCM", header.cipher.alg)
        assertEquals(listOf(Argon2Params(131_072, 4, 1)), kdf.paramsSeen)
    }

    @Test fun `falls back to 64 MiB and 6 iterations when 128 MiB cannot be allocated`() {
        val lowMemory = BackupCrypto(TestKdf(maxMemoryKiB = 65_536), clock = { 0 })
        val bytes = ByteArrayOutputStream().also { lowMemory.export(payload, passphrase.toCharArray(), it) }.toByteArray()
        val header = parsed(bytes).header
        assertEquals(65_536, header.kdf.memoryKiB)
        assertEquals(6, header.kdf.iterations)
        assertTrue(lowMemory.decrypt(parsed(bytes), passphrase.toCharArray()) is DecryptResult.Success)
    }

    @Test fun `no memory for either param set is reported, nothing written`() {
        val tiny = BackupCrypto(TestKdf(maxMemoryKiB = 1024), clock = { 0 })
        val out = ByteArrayOutputStream()
        try {
            tiny.export(payload, passphrase.toCharArray(), out)
            fail("expected KdfMemoryException")
        } catch (expected: KdfMemoryException) {
        }
        assertEquals(0, out.size())
    }

    @Test fun `every export uses a fresh salt, IV and ciphertext`() {
        val a = parsed(exportBytes())
        val b = parsed(exportBytes())
        assertFalse(a.header.kdf.salt == b.header.kdf.salt)
        assertFalse(a.header.cipher.iv == b.header.cipher.iv)
        assertFalse(a.ciphertext.contentEquals(b.ciphertext))
        assertEquals(16, Base64.getDecoder().decode(a.header.kdf.salt).size)
        assertEquals(12, Base64.getDecoder().decode(a.header.cipher.iv).size)
    }

    @Test fun `the file never contains a password or the passphrase in clear`() {
        val text = exportBytes().decodeToString()
        listOf("p@ss", "s3cret", "Google", "a@b.com", passphrase).forEach { assertFalse(it, text.contains(it)) }
    }

    // ---- section 5: wrong passphrase, tampering ----------------------------------------------------

    @Test fun `wrong passphrase fails with one message for both causes`() {
        assertEquals(BackupError.WrongPassphraseOrDamaged, decryptError(exportBytes(), "correct horse batterY"))
    }

    @Test fun `flipping one ciphertext byte fails`() {
        val bytes = exportBytes()
        val ct = Base64.getDecoder().decode(readCiphertext(bytes))
        listOf(0, ct.size / 2, ct.size - 1).forEach { i ->
            val flipped = ct.copyOf().also { it[i] = (it[i].toInt() xor 1).toByte() }
            assertEquals("byte $i", BackupError.WrongPassphraseOrDamaged, decryptError(bytes.withField("ciphertext", JsonPrimitive(b64(flipped)))))
        }
    }

    private fun readCiphertext(bytes: ByteArray): String =
        (Json.parseToJsonElement(bytes.decodeToString()).jsonObject.getValue("ciphertext") as JsonPrimitive).content

    @Test fun `changing any header field fails (AAD)`() {
        val bytes = exportBytes()
        val tampered = mapOf(
            "kdf.iterations" to JsonPrimitive(5),
            "kdf.memoryKiB" to JsonPrimitive(131_073),
            "kdf.parallelism" to JsonPrimitive(2),
            "createdAt" to JsonPrimitive(1_765_650_000_001),
            "cipher.iv" to JsonPrimitive(b64(ByteArray(12))),
            "kdf.salt" to JsonPrimitive(b64(ByteArray(16))),
        )
        tampered.forEach { (field, value) ->
            assertEquals(field, BackupError.WrongPassphraseOrDamaged, decryptError(bytes.withField(field, value)))
        }
    }

    @Test fun `the KDF is told the params from the header, not defaults`() {
        val bytes = exportBytes().withField("kdf.iterations", JsonPrimitive(7))
        kdf.paramsSeen.clear()
        decrypt(bytes)
        assertEquals(listOf(Argon2Params(131_072, 7, 1)), kdf.paramsSeen)
    }

    @Test fun `reformatting the JSON without changing values still decrypts (canonical AAD)`() {
        val root = Json.parseToJsonElement(exportBytes().decodeToString()).jsonObject
        val reordered = JsonObject(root.entries.reversed().associate { it.key to it.value })
        val spaced = Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), reordered)
        assertTrue(decrypt(spaced.encodeToByteArray()) is DecryptResult.Success)
    }

    // ---- section 5: version and KDF bounds, checked before deriving ---------------------------------

    @Test fun `version 3 is reported as made by a newer version`() {
        assertEquals(BackupError.NewerVersion, readError(exportBytes().withField("version", JsonPrimitive(3))))
        assertEquals("only the export derived a key", 1, kdf.calls)
    }

    @Test fun `version 0 is not an export`() {
        assertEquals(BackupError.NotAnExport, readError(exportBytes().withField("version", JsonPrimitive(0))))
    }

    @Test fun `changing the version in the header fails (AAD)`() {
        assertEquals(
            BackupError.WrongPassphraseOrDamaged,
            decryptError(exportBytes().withField("version", JsonPrimitive(1))),
        )
    }

    @Test fun `not an export - wrong format, garbage, empty, unknown or missing fields`() {
        val good = exportBytes()
        assertEquals(BackupError.NotAnExport, readError(good.withField("format", JsonPrimitive("other-app"))))
        assertEquals(BackupError.NotAnExport, readError(good.withField("kdf.alg", JsonPrimitive("scrypt"))))
        assertEquals(BackupError.NotAnExport, readError(good.withField("cipher.alg", JsonPrimitive("AES-128-CBC"))))
        assertEquals(BackupError.NotAnExport, readError(good.withField("extra", JsonPrimitive(1))))
        assertEquals(BackupError.NotAnExport, readError(good.withField("ciphertext", JsonPrimitive("not base64!"))))
        assertEquals(BackupError.NotAnExport, readError("not json".encodeToByteArray()))
        assertEquals(BackupError.NotAnExport, readError(ByteArray(0)))
        assertEquals(BackupError.NotAnExport, readError("""{"format":"password-storage-export","version":1}""".encodeToByteArray()))
        assertEquals(BackupError.NotAnExport, readError("[1,2,3]".encodeToByteArray()))
    }

    @Test fun `out-of-range KDF params are rejected before any derivation`() {
        val good = exportBytes()
        val callsAfterExport = kdf.calls
        listOf(
            "kdf.memoryKiB" to 8_191, "kdf.memoryKiB" to 262_145, "kdf.iterations" to 0, "kdf.iterations" to 11,
            "kdf.parallelism" to 0, "kdf.parallelism" to 5,
        ).forEach { (field, value) ->
            assertEquals("$field=$value", BackupError.BadKdfParams, readError(good.withField(field, JsonPrimitive(value))))
        }
        assertEquals(BackupError.BadKdfParams, readError(good.withField("kdf.salt", JsonPrimitive(b64(ByteArray(15))))))
        assertEquals(BackupError.BadKdfParams, readError(good.withField("cipher.iv", JsonPrimitive(b64(ByteArray(16))))))
        assertEquals("no derivation for rejected files", callsAfterExport, kdf.calls)
    }

    @Test fun `bounds edges are accepted`() {
        val good = exportBytes()
        listOf("kdf.memoryKiB" to 8_192, "kdf.memoryKiB" to 262_144, "kdf.iterations" to 1, "kdf.iterations" to 10,
            "kdf.parallelism" to 1, "kdf.parallelism" to 4).forEach { (field, value) ->
            assertTrue("$field=$value", read(good.withField(field, JsonPrimitive(value))) is ReadResult.Parsed)
        }
    }

    @Test fun `files over 10 MB are rejected without reading them whole`() {
        var served = 0L
        val huge = object : InputStream() {
            override fun read(): Int = if (served++ < 50L * 1024 * 1024) ' '.code else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (served >= 50L * 1024 * 1024) return -1
                b.fill(' '.code.toByte(), off, off + len)
                served += len
                return len
            }
        }
        assertEquals(BackupError.TooLarge, (crypto.read(huge) as ReadResult.Failed).error)
        assertTrue("stopped near the cap, read $served", served <= ExportFormat.MAX_FILE_BYTES + 64 * 1024)
    }

    @Test fun `exactly 10 MB is not rejected as too large`() {
        val bytes = ByteArray(ExportFormat.MAX_FILE_BYTES) { ' '.code.toByte() }
        assertEquals(BackupError.NotAnExport, readError(bytes)) // whitespace only: not too large, just not an export
    }

    // ---- passphrase rules & wiping ------------------------------------------------------------------

    @Test fun `passphrase shorter than 12 characters is refused and still wiped`() {
        val short = "elevenchars".toCharArray()
        try {
            crypto.export(payload, short, ByteArrayOutputStream())
            fail("short passphrase accepted")
        } catch (expected: IllegalArgumentException) {
        }
        assertTrue(short.all { it == '\u0000' })
    }

    @Test fun `passphrase arrays and derived keys are wiped after export and decrypt`() {
        val exportPass = passphrase.toCharArray()
        val out = ByteArrayOutputStream()
        crypto.export(payload, exportPass, out)
        assertTrue(exportPass.all { it == '\u0000' })

        val decryptPass = passphrase.toCharArray()
        crypto.decrypt(parsed(out.toByteArray()), decryptPass)
        assertTrue(decryptPass.all { it == '\u0000' })

        val wrongPass = "wrong passphrase!".toCharArray()
        crypto.decrypt(parsed(out.toByteArray()), wrongPass)
        assertTrue(wrongPass.all { it == '\u0000' })

        assertEquals(3, kdf.keysIssued.size)
        assertTrue(kdf.keysIssued.all { it.isWiped })
    }

    @Test fun `entries never print secrets`() {
        val text = payload.toString() + payload.entries.first().toString()
        assertFalse(text.contains("p@ss"))
        assertFalse(text.contains("a@b.com"))
        assertFalse(payload.entries[2].toString().contains("0042"))
    }
}
