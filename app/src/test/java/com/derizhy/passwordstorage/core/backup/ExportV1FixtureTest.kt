package com.derizhy.passwordstorage.core.backup

import com.derizhy.passwordstorage.domain.SortMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/**
 * v3-features.md §3: a format version 1 file still imports.
 *
 * `backup/export-v1.json` was written by the pre-v3 export code (BackupCrypto + [TestKdf], format
 * version 1, entries without `pin`). [TestKdf] stands in for Argon2id on the JVM, so this fixture is
 * only decryptable with it: the header says argon2id 128 MiB / t=4, as real exports do.
 *
 * Contents (Custom order, by sortOrder): Bank (email a@b.co, password "0042"),
 * Shop (phone +6281234567, password "p3"), Google (username me, password "  spaced pw  ").
 */
class ExportV1FixtureTest {

    private val crypto = BackupCrypto(TestKdf())

    private fun fixture(): ByteArray =
        requireNotNull(javaClass.getResourceAsStream("/backup/export-v1.json")) { "fixture missing" }.use { it.readBytes() }

    private fun parsed(bytes: ByteArray = fixture()): ParsedExport =
        (crypto.read(ByteArrayInputStream(bytes)) as ReadResult.Parsed).file

    private fun decrypt(bytes: ByteArray = fixture()): DecryptResult = crypto.decrypt(parsed(bytes), PASSPHRASE.toCharArray())

    @Test fun `fixture is a version 1 file without pin keys in its header`() {
        val header = parsed().header
        assertEquals(1, header.version)
        assertEquals(ExportFormat.NAME, header.format)
    }

    @Test fun `version 1 file decrypts and reports its version`() {
        val r = decrypt()
        assertTrue("got $r", r is DecryptResult.Success)
        r as DecryptResult.Success
        assertEquals(1, r.version)
        assertEquals(SortMode.CUSTOM, r.payload.sortMode)
        assertEquals(3, r.payload.entries.size)
        r.payload.entries.forEach { assertNull(it.pin) } // absent in v1 → null
    }

    @Test fun `version 1 file imports with Replace in file order with passwords untouched`() {
        val r = decrypt() as DecryptResult.Success
        val plan = ImportPlanner.plan(r.payload, emptyList(), ImportMode.REPLACE, r.version)
        assertEquals(0, plan.invalid)
        assertEquals(SortMode.CUSTOM, plan.sortMode)
        assertEquals(listOf("Bank", "Shop", "Google"), plan.rows.map { it.entry.service })
        assertEquals(listOf<String?>("0042", "p3", "  spaced pw  "), plan.rows.map { it.entry.password })
        assertEquals(listOf<String?>(null, null, null), plan.rows.map { it.entry.pin })
        assertEquals(listOf(1_700_000_200_000, 1_700_000_400_000, 1_700_000_000_000), plan.rows.map { it.createdAt })
    }

    @Test fun `version 1 file merges, skipping duplicates`() {
        val r = decrypt() as DecryptResult.Success
        val current = listOf(
            com.derizhy.passwordstorage.domain.Entry(1, "bank", null, "a@b.co", null, "0042", 0, 0),
        )
        val plan = ImportPlanner.plan(r.payload, current, ImportMode.MERGE, r.version)
        assertEquals(1, plan.duplicates)
        assertEquals(listOf("Google", "Shop"), plan.rows.map { it.entry.service }) // file order kept
    }

    @Test fun `tampered version 1 header still fails`() {
        listOf(
            "version" to JsonPrimitive(2),
            "createdAt" to JsonPrimitive(1),
            "kdf.iterations" to JsonPrimitive(5),
        ).forEach { (field, value) ->
            val r = decrypt(fixture().withField(field, value))
            assertEquals(field, DecryptResult.Failed(BackupError.WrongPassphraseOrDamaged), r)
        }
    }

    @Test fun `wrong passphrase fails on the fixture`() {
        val r = crypto.decrypt(parsed(), "not the fixture passphrase".toCharArray())
        assertEquals(DecryptResult.Failed(BackupError.WrongPassphraseOrDamaged), r)
    }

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

    private companion object {
        const val PASSPHRASE = "fixture-v1-passphrase"
    }
}
