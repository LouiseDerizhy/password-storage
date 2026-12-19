package com.derizhy.passwordstorage.core.backup

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicReference

public sealed interface ExportOutcome {
    public data class Exported(val count: Int) : ExportOutcome
    public data object Failed : ExportOutcome
    public data object Cancelled : ExportOutcome
}

/**
 * App-scoped bridge between the export screen and the system "save file" picker (C1, option A).
 *
 * Opening the picker sends the app to the background, and auto-lock (security.md §2) then locks the
 * vault, tearing down every vault screen. So the encrypted file is produced BEFORE the picker opens
 * (passphrase, plaintext and key already wiped), parked here, and written when the picker returns,
 * even if the vault is locked by then. The parked bytes are the finished export file: ciphertext
 * and its public header, useless without the passphrase. They are dropped right after the write or
 * a cancel. Nothing goes to a temp or cache file.
 */
public class ExportHandoff {
    private class Pending(val bytes: ByteArray, val count: Int)

    private val pending = AtomicReference<Pending?>(null)
    private val _outcome = MutableStateFlow<ExportOutcome?>(null)

    /** The latest unconsumed outcome; the first screen that shows it calls [consumeOutcome]. */
    public val outcome: StateFlow<ExportOutcome?> = _outcome.asStateFlow()

    /** File names for the activity to open the picker with (CreateDocument). */
    public val pickRequests: Channel<String> = Channel(Channel.CONFLATED)

    public val hasPending: Boolean get() = pending.get() != null

    /** Parks the finished export file and asks for the picker. */
    public fun prepare(fileBytes: ByteArray, count: Int, fileName: String) {
        pending.set(Pending(fileBytes, count))
        _outcome.value = null
        pickRequests.trySend(fileName)
    }

    /** The picker returned a destination: writes the parked file to [open]'s stream, once. Blocking I/O. */
    public fun deliver(open: () -> OutputStream?) {
        val p = pending.getAndSet(null) ?: return
        _outcome.value = try {
            val stream = open() ?: throw IOException("No output stream for the chosen file")
            stream.use { it.write(p.bytes); it.flush() }
            ExportOutcome.Exported(p.count)
        } catch (e: IOException) {
            ExportOutcome.Failed
        } catch (e: SecurityException) {
            ExportOutcome.Failed
        } finally {
            p.bytes.fill(0)
        }
    }

    /** The picker was dismissed: the parked file is dropped. */
    public fun cancel() {
        val p = pending.getAndSet(null) ?: return
        p.bytes.fill(0)
        _outcome.value = ExportOutcome.Cancelled
    }

    /** Returns the outcome once (null if none or already taken). */
    public fun consumeOutcome(): ExportOutcome? {
        while (true) {
            val current = _outcome.value ?: return null
            if (_outcome.compareAndSet(current, null)) return current
        }
    }
}
