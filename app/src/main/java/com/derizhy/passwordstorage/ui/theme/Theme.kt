package com.derizhy.passwordstorage.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.derizhy.passwordstorage.domain.ThemeMode

/**
 * Maps the monochrome tokens onto every Material 3 slot so stock components never fall back to
 * the default (purple) baseline palette. Dynamic color is never used.
 */
private fun VaultColors.toColorScheme(dark: Boolean): ColorScheme {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = accent,
        onPrimaryContainer = onAccent,
        inversePrimary = onAccent,
        secondary = textSecondary,
        onSecondary = bg,
        secondaryContainer = surfaceHigh,
        onSecondaryContainer = textPrimary,
        tertiary = textSecondary,
        onTertiary = bg,
        tertiaryContainer = surfaceHigh,
        onTertiaryContainer = textPrimary,
        background = bg,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceHigh,
        onSurfaceVariant = textSecondary,
        surfaceTint = bg,
        inverseSurface = textPrimary,
        inverseOnSurface = bg,
        error = danger,
        onError = bg,
        errorContainer = surfaceHigh,
        onErrorContainer = danger,
        outline = outline,
        outlineVariant = outline,
        scrim = Black,
        surfaceBright = surfaceHigh,
        surfaceDim = bg,
        surfaceContainerLowest = bg,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surfaceHigh,
        surfaceContainerHighest = surfaceHigh,
    )
}

private val DarkScheme = DarkVaultColors.toColorScheme(dark = true)
private val LightScheme = LightVaultColors.toColorScheme(dark = false)

private val LocalVaultColors = staticCompositionLocalOf { DarkVaultColors }

/** Whether [mode] resolves to dark right now (SYSTEM follows the device setting). */
@Composable
@ReadOnlyComposable
public fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/**
 * [darkTheme] defaults to the system setting; the app passes the Settings choice ([ThemeMode.isDark]).
 * Dark is the primary design; light is its exact inverse.
 */
@Composable
public fun PasswordStorageTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val vaultColors = if (darkTheme) DarkVaultColors else LightVaultColors
    CompositionLocalProvider(LocalVaultColors provides vaultColors) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkScheme else LightScheme,
            typography = VaultTypography,
            shapes = VaultShapes,
            content = content,
        )
    }
}

/** Access the semantic tokens: `VaultTheme.colors.textSecondary`. */
public object VaultTheme {
    public val colors: VaultColors
        @Composable @ReadOnlyComposable
        get() = LocalVaultColors.current
}
