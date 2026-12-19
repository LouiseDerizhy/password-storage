package com.derizhy.passwordstorage.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import com.derizhy.passwordstorage.domain.ThemeMode

/**
 * Tells the platform about the app's theme choice so the window background (`values-night`) and
 * system dialogs match it. Android 12+ only (UiModeManager.setApplicationNightMode); on older
 * versions Compose alone applies the theme, and only the pre-Compose window background follows
 * the device setting.
 */
internal object ThemeSystemSync {
    fun apply(context: Context, mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val uiModeManager = context.getSystemService(UiModeManager::class.java) ?: return
        val night = when (mode) {
            ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
        }
        uiModeManager.setApplicationNightMode(night)
    }
}
