package com.derizhy.passwordstorage.core.security

import com.derizhy.passwordstorage.core.security.ClipboardClearPolicy.ClipView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardClearPolicyTest {
    private val ours = "token-1"

    @Test fun `foreground - clears only our own clip`() {
        assertTrue(ClipboardClearPolicy.shouldClear(ours, ClipView.Readable(ours), changedSinceCopy = false))
        assertFalse(ClipboardClearPolicy.shouldClear(ours, ClipView.Readable("other"), changedSinceCopy = false))
        assertFalse(ClipboardClearPolicy.shouldClear(ours, ClipView.Readable(null), changedSinceCopy = false))
    }

    @Test fun `foreground - token wins over the change flag`() {
        assertTrue(ClipboardClearPolicy.shouldClear(ours, ClipView.Readable(ours), changedSinceCopy = true))
    }

    @Test fun `background - clears unless someone else copied since`() {
        assertTrue(ClipboardClearPolicy.shouldClear(ours, ClipView.NotReadable, changedSinceCopy = false))
        assertFalse(ClipboardClearPolicy.shouldClear(ours, ClipView.NotReadable, changedSinceCopy = true))
    }

    @Test fun `nothing to clear when we have not copied`() {
        assertFalse(ClipboardClearPolicy.shouldClear(null, ClipView.Readable(ours), changedSinceCopy = false))
        assertFalse(ClipboardClearPolicy.shouldClear(null, ClipView.NotReadable, changedSinceCopy = false))
    }
}
