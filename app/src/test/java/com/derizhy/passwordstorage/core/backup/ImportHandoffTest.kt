package com.derizhy.passwordstorage.core.backup

import com.derizhy.passwordstorage.core.crypto.Argon2Params
import com.derizhy.passwordstorage.domain.SortMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

class ImportHandoffTest {

    private val crypto = BackupCrypto(TestKdf(), exportParams = listOf(Argon2Params(8_192, 1, 1)), clock = { 0 })
    private val handoff = ImportHandoff()

    private fun exportFile(): ByteArray = ByteArrayOutputStream().also {
        crypto.export(ExportPayload(SortMode.ALPHA_ASC, emptyList()), "a long passphrase".toCharArray(), it)
    }.toByteArray()

    private fun deliver(bytes: ByteArray) = handoff.deliver(crypto) { ByteArrayInputStream(bytes) }

    @Test
    fun `valid file is parked as Ready and taken once`() {
        deliver(exportFile())
        assertTrue(handoff.pending.value is PickedFile.Ready)
        assertTrue(handoff.take() is PickedFile.Ready)
        assertNull(handoff.take())
        assertNull(handoff.pending.value)
    }

    @Test
    fun `format, version and KDF-param errors are each reported`() {
        deliver("{\"format\":\"something-else\",\"version\":1}".encodeToByteArray())
        assertEquals(PickedFile.Rejected(ImportFileError.NotAnExport), handoff.take())

        val newer = exportFile().decodeToString().replace("\"version\":2,", "\"version\":3,").encodeToByteArray()
        deliver(newer)
        assertEquals(PickedFile.Rejected(ImportFileError.NewerVersion), handoff.take())

        val badParams = exportFile().decodeToString().replace("\"iterations\":1,", "\"iterations\":99,").encodeToByteArray()
        deliver(badParams)
        assertEquals(PickedFile.Rejected(ImportFileError.BadKdfParams), handoff.take())
    }

    @Test
    fun `file over 10 MB is rejected as too large`() {
        deliver(ByteArray(ExportFormat.MAX_FILE_BYTES + 1) { ' '.code.toByte() })
        assertEquals(PickedFile.Rejected(ImportFileError.TooLarge), handoff.take())
    }

    @Test
    fun `unreadable stream is reported, not thrown`() {
        handoff.deliver(crypto) { null }
        assertEquals(PickedFile.Rejected(ImportFileError.Unreadable), handoff.take())

        handoff.deliver(crypto) {
            object : InputStream() {
                override fun read(): Int = throw IOException("provider gone")
            }
        }
        assertEquals(PickedFile.Rejected(ImportFileError.Unreadable), handoff.take())

        handoff.deliver(crypto) { throw SecurityException("permission revoked") }
        assertEquals(PickedFile.Rejected(ImportFileError.Unreadable), handoff.take())
    }

    @Test
    fun `pick requests are conflated`() {
        handoff.requestPick()
        handoff.requestPick()
        assertTrue(handoff.pickRequests.tryReceive().isSuccess)
        assertTrue(handoff.pickRequests.tryReceive().isFailure)
    }
}
