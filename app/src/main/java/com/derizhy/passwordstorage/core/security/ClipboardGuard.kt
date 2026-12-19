package com.derizhy.passwordstorage.core.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.annotation.MainThread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * security.md §4: copying a password marks the clip as sensitive (hidden from the clipboard preview
 * on API 33+) and clears it after 30 s if the clipboard still holds our clip.
 *
 * "Still ours": in the foreground the clip's description carries our random token. In the
 * background Android (API 29+) hides the clipboard from us, so we fall back to whether a clip-changed
 * event that we did not cause was seen since our copy. If the process is killed before the timer
 * fires, the clip is not cleared (Android 13+ also clears it after ~1 h).
 */
/** Copies a secret to the clipboard, marked sensitive and auto-cleared. Implemented by [ClipboardGuard]. */
public interface SensitiveClipboard {
    /** Main thread only. */
    public fun copySensitive(label: String, text: CharSequence)
}

public class ClipboardGuard(
    context: Context,
    private val scope: CoroutineScope,
    private val clearAfterMillis: Long = CLEAR_AFTER_MILLIS,
) : SensitiveClipboard {
    private val clipboard: ClipboardManager =
        checkNotNull(context.getSystemService(ClipboardManager::class.java))

    private var ourToken: String? = null
    private var changedSinceCopy = false
    private var pendingOwnChanges = 0
    private var clearJob: Job? = null

    init {
        clipboard.addPrimaryClipChangedListener {
            if (pendingOwnChanges > 0) pendingOwnChanges-- else changedSinceCopy = true
        }
    }

    /** Copies [text] as a sensitive clip and schedules the auto-clear. [scope] must use the main dispatcher. */
    @MainThread
    override fun copySensitive(label: String, text: CharSequence) {
        val token = UUID.randomUUID().toString()
        val clip = ClipData.newPlainText(label, text).apply {
            description.extras = PersistableBundle().apply {
                putBoolean(EXTRA_IS_SENSITIVE, true)
                putString(EXTRA_TOKEN, token)
            }
        }
        pendingOwnChanges++
        clipboard.setPrimaryClip(clip)
        ourToken = token
        changedSinceCopy = false
        clearJob?.cancel()
        clearJob = scope.launch {
            delay(clearAfterMillis)
            clearIfStillOurs()
        }
    }

    @MainThread
    private fun clearIfStillOurs() {
        val description = try {
            clipboard.primaryClipDescription
        } catch (_: SecurityException) {
            null
        }
        val view = if (description != null) {
            ClipboardClearPolicy.ClipView.Readable(description.extras?.getString(EXTRA_TOKEN))
        } else {
            ClipboardClearPolicy.ClipView.NotReadable
        }
        if (ClipboardClearPolicy.shouldClear(ourToken, view, changedSinceCopy)) {
            pendingOwnChanges++
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
        ourToken = null
    }

    public companion object {
        public const val CLEAR_AFTER_MILLIS: Long = 30_000

        /** ClipDescription.EXTRA_IS_SENSITIVE (API 33); the same key is honored by some older OEM builds. */
        internal const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
        private const val EXTRA_TOKEN = "com.derizhy.passwordstorage.CLIP_TOKEN"
    }
}

/** Pure decision for the auto-clear (unit-tested). */
internal object ClipboardClearPolicy {
    sealed interface ClipView {
        /** Foreground: we can see the current clip's token (null if it is someone else's clip). */
        data class Readable(val token: String?) : ClipView

        /** Background (API 29+) or empty: the clipboard is hidden from us. */
        data object NotReadable : ClipView
    }

    fun shouldClear(ourToken: String?, view: ClipView, changedSinceCopy: Boolean): Boolean {
        if (ourToken == null) return false
        return when (view) {
            is ClipView.Readable -> view.token == ourToken
            ClipView.NotReadable -> !changedSinceCopy
        }
    }
}
