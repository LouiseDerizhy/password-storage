package com.derizhy.passwordstorage.core.backup

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

class ExportHandoffTest {
    private val handoff = ExportHandoff()
    private val file = "{\"format\":\"password-storage-export\"}".encodeToByteArray()

    @Test fun `prepare asks for the picker with the file name`() {
        handoff.prepare(file, count = 3, fileName = "password-storage-export-20261214-0930.json")
        assertEquals("password-storage-export-20261214-0930.json", handoff.pickRequests.tryReceive().getOrNull())
        assertTrue(handoff.hasPending)
    }

    @Test fun `deliver writes the prepared bytes once, then forgets them`() = runBlocking {
        val parked = file.copyOf()
        handoff.prepare(parked, count = 3, fileName = "x.json")
        val out = ByteArrayOutputStream()
        handoff.deliver { out }
        assertArrayEquals(file, out.toByteArray())
        assertTrue("parked copy wiped", parked.all { it == 0.toByte() })
        assertEquals(ExportOutcome.Exported(3), handoff.consumeOutcome())
        assertNull("consumed once", handoff.consumeOutcome())
        assertFalse(handoff.hasPending)

        val again = ByteArrayOutputStream()
        handoff.deliver { again }
        assertEquals("nothing left to write", 0, again.size())
    }

    @Test fun `the stream is always closed`() = runBlocking {
        var closed = false
        handoff.prepare(file, count = 1, fileName = "x.json")
        handoff.deliver {
            object : OutputStream() {
                override fun write(b: Int) = Unit
                override fun close() { closed = true }
            }
        }
        assertTrue(closed)
    }

    @Test fun `a write error is reported and the bytes are dropped`() = runBlocking {
        handoff.prepare(file, count = 2, fileName = "x.json")
        handoff.deliver {
            object : OutputStream() {
                override fun write(b: Int) = throw IOException("disk full")
            }
        }
        assertEquals(ExportOutcome.Failed, handoff.consumeOutcome())
        assertFalse(handoff.hasPending)
    }

    @Test fun `no stream from the provider is a failure`() = runBlocking {
        handoff.prepare(file, count = 2, fileName = "x.json")
        handoff.deliver { null }
        assertEquals(ExportOutcome.Failed, handoff.consumeOutcome())
    }

    @Test fun `cancel drops the bytes and reports Cancelled`() {
        handoff.prepare(file, count = 2, fileName = "x.json")
        handoff.cancel()
        assertFalse(handoff.hasPending)
        assertEquals(ExportOutcome.Cancelled, handoff.consumeOutcome())
    }

    @Test fun `cancel without a pending export reports nothing`() {
        handoff.cancel()
        assertNull(handoff.consumeOutcome())
    }
}
