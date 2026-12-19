package com.derizhy.passwordstorage.core.security

import android.view.Window
import android.view.WindowManager

/** security.md §4: blocks screenshots, screen recording and the recents thumbnail. */
public object SecureWindow {
    public fun apply(window: Window) {
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
    }
}
