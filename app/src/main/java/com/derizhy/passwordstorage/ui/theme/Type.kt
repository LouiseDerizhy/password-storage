package com.derizhy.passwordstorage.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.derizhy.passwordstorage.R

// Bundled fonts only — no downloadable Google Fonts (they need network).
public val InterFamily: FontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
)

public val MonoFamily: FontFamily = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
)

// Scale from ui-design.md: Display 32/600, Title 22/600, Body 16/400, Label 14/500, Caption 12/400.
private val Display = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.SemiBold,
    fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = (-0.2).sp,
)
private val Title = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.SemiBold,
    fontSize = 22.sp, lineHeight = 28.sp, letterSpacing = (-0.2).sp,
)
private val Body = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.Normal,
    fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.sp,
)
private val BodyMedium = Body.copy(fontWeight = FontWeight.Medium)
private val Label = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.Medium,
    fontSize = 14.sp, lineHeight = 20.sp, letterSpacing = 0.1.sp,
)
private val Caption = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.Normal,
    fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.sp,
)

/** Digits on the PIN pad keys. */
public val PinKeyDigit: TextStyle = TextStyle(
    fontFamily = InterFamily, fontWeight = FontWeight.Normal,
    fontSize = 28.sp, lineHeight = 36.sp, letterSpacing = 0.sp,
)

/** Monospace style for the password reveal and the PIN dots area. */
public val MonoBody: TextStyle = Body.copy(fontFamily = MonoFamily)

internal val VaultTypography = Typography(
    displayLarge = Display,
    displayMedium = Display,
    displaySmall = Display,
    headlineLarge = Title,
    headlineMedium = Title,
    headlineSmall = Title,
    titleLarge = Title,
    titleMedium = BodyMedium,
    titleSmall = Label,
    bodyLarge = Body,
    bodyMedium = Body,
    bodySmall = Caption,
    labelLarge = Label,
    labelMedium = Label,
    labelSmall = Caption,
)
