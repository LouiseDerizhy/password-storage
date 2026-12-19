package com.derizhy.passwordstorage.core.backup

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.io.InputStream

/** Why a picked file cannot be imported, found before any passphrase is asked for. */
public enum class ImportFileError { TooLarge, NotAnExport, NewerVersion, BadKdfParams, Unreadable }

/** The result of reading a picked file: a checked header + ciphertext, or why it was rejected. */
public sealed interface PickedFile {
    public class Ready(public val file: ParsedExport) : PickedFile {
        override fun toString(): String = "PickedFile.Ready"
    }

    public data class Rejected(val error: ImportFileError) : PickedFile
}

/**
 * App-scoped bridge between the system "open file" picker and the import screen (mirror of
 * [ExportHandoff]).
 *
 * Opening the picker sends the app to the background, and auto-lock (security.md §2) then locks the
 * vault, tearing down every vault screen. So the activity reads the picked file as soon as the
 * picker returns, even while locked, and parks the result here; once the vault is unlocked again
 * the app opens the import screen, which [take]s it. Reading is [BackupCrypto.read]: 10 MB cap,
 * format/version/KDF-bounds checks, no key derivation. The parked value is the file's public header
 * and its ciphertext: useless without the passphrase. Nothing goes to a temp or cache file.
 */
public class ImportHandoff {
    private val _pending = MutableStateFlow<PickedFile?>(null)

    /** A picked file waiting for the import screen. */
    public val pending: StateFlow<PickedFile?> = _pending.asStateFlow()

    /** Signals for the activity to open the picker (OpenDocument). */
    public val pickRequests: Channel<Unit> = Channel(Channel.CONFLATED)

    public fun requestPick() {
        pickRequests.trySend(Unit)
    }

    /** The picker returned a file: reads and checks it through [crypto], once. Blocking I/O. */
    public fun deliver(crypto: BackupCrypto, open: () -> InputStream?) {
        _pending.value = try {
            val stream = open() ?: throw IOException("No input stream for the chosen file")
            when (val result = stream.use(crypto::read)) {
                is ReadResult.Parsed -> PickedFile.Ready(result.file)
                is ReadResult.Failed -> PickedFile.Rejected(result.error.toFileError())
            }
        } catch (e: IOException) {
            PickedFile.Rejected(ImportFileError.Unreadable)
        } catch (e: SecurityException) {
            PickedFile.Rejected(ImportFileError.Unreadable)
        }
    }

    /** Returns the parked file once (null if none or already taken). */
    public fun take(): PickedFile? {
        while (true) {
            val current = _pending.value ?: return null
            if (_pending.compareAndSet(current, null)) return current
        }
    }

    public fun clear() {
        _pending.value = null
    }

    private companion object {
        fun BackupError.toFileError(): ImportFileError = when (this) {
            BackupError.TooLarge -> ImportFileError.TooLarge
            BackupError.NewerVersion -> ImportFileError.NewerVersion
            BackupError.BadKdfParams -> ImportFileError.BadKdfParams
            // read() never derives or decrypts, so the last two cannot happen here.
            BackupError.NotAnExport, BackupError.WrongPassphraseOrDamaged, BackupError.NotEnoughMemory ->
                ImportFileError.NotAnExport
        }
    }
}
