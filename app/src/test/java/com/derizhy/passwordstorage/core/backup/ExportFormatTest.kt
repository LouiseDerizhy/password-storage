package com.derizhy.passwordstorage.core.backup

import org.junit.Assert.assertEquals
import org.junit.Test

class ExportFormatTest {

    private val header = ExportHeader(
        format = ExportFormat.NAME,
        version = 1,
        createdAt = 1_765_650_000_000,
        kdf = KdfSpec(alg = "argon2id", memoryKiB = 131_072, iterations = 4, parallelism = 1, salt = "c2FsdHNhbHRzYWx0c2FsdA=="),
        cipher = CipherSpec(alg = "AES-256-GCM", iv = "aXZpdml2aXZpdml2"),
    )

    @Test fun `canonical header bytes are fixed key order and no whitespace`() {
        val expected = """{"format":"password-storage-export","version":1,"createdAt":1765650000000,""" +
            """"kdf":{"alg":"argon2id","memoryKiB":131072,"iterations":4,"parallelism":1,"salt":"c2FsdHNhbHRzYWx0c2FsdA=="},""" +
            """"cipher":{"alg":"AES-256-GCM","iv":"aXZpdml2aXZpdml2"}}"""
        assertEquals(expected, ExportFormat.canonicalHeader(header).decodeToString())
    }

    @Test fun `canonical bytes are stable across calls`() {
        assertEquals(
            ExportFormat.canonicalHeader(header).decodeToString(),
            ExportFormat.canonicalHeader(header.copy()).decodeToString(),
        )
    }

    @Test fun `any field change changes the canonical bytes`() {
        val base = ExportFormat.canonicalHeader(header).decodeToString()
        listOf(
            header.copy(version = 2),
            header.copy(createdAt = 1),
            header.copy(kdf = header.kdf.copy(iterations = 5)),
            header.copy(kdf = header.kdf.copy(memoryKiB = 65_536)),
            header.copy(kdf = header.kdf.copy(salt = "AAAAAAAAAAAAAAAAAAAAAA==")),
            header.copy(cipher = header.cipher.copy(iv = "AAAAAAAAAAAAAAAA")),
        ).forEach { assertEquals(false, ExportFormat.canonicalHeader(it).decodeToString() == base) }
    }
}
