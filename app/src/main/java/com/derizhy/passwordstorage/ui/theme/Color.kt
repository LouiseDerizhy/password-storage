package com.derizhy.passwordstorage.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Raw palette — the ONLY place in the app where Color(0x...) literals are allowed (ui-design.md).
internal val Black = Color(0xFF000000)
internal val White = Color(0xFFFFFFFF)

internal val Surface0F = Color(0xFF0F0F0F)
internal val Surface1A = Color(0xFF1A1A1A)
internal val Outline2A = Color(0xFF2A2A2A)
internal val Gray8A = Color(0xFF8A8A8A)
internal val DangerDark = Color(0xFFFF453A)

internal val SurfaceF5 = Color(0xFFF5F5F5)
internal val SurfaceEB = Color(0xFFEBEBEB)
internal val OutlineD6 = Color(0xFFD6D6D6)
internal val Gray6B = Color(0xFF6B6B6B)
internal val DangerLight = Color(0xFFD70015)

/** Semantic tokens from ui-design.md. Prefer these (or the mapped MaterialTheme.colorScheme) in UI code. */
@Immutable
public data class VaultColors(
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val outline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
)

internal val DarkVaultColors = VaultColors(
    bg = Black,
    surface = Surface0F,
    surfaceHigh = Surface1A,
    outline = Outline2A,
    textPrimary = White,
    textSecondary = Gray8A,
    accent = White,
    onAccent = Black,
    danger = DangerDark,
)

internal val LightVaultColors = VaultColors(
    bg = White,
    surface = SurfaceF5,
    surfaceHigh = SurfaceEB,
    outline = OutlineD6,
    textPrimary = Black,
    textSecondary = Gray6B,
    accent = Black,
    onAccent = White,
    danger = DangerLight,
)
