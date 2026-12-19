package com.derizhy.passwordstorage.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme
import com.derizhy.passwordstorage.ui.theme.PinKeyDigit

/**
 * 3×4 grid of 72dp circular keys: 1–9, then [biometric or empty] · 0 · backspace.
 * Haptic KEYBOARD_TAP on every press. Disabled keys (verifying / lockout) do nothing; the biometric
 * key has its own [biometricEnabled] so it stays usable during a PIN lockout.
 */
@Composable
public fun PinPad(
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onBiometric: (() -> Unit)? = null,
    biometricEnabled: Boolean = enabled,
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(Dimens.PinKeyGapV),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        listOf(listOf(1, 2, 3), listOf(4, 5, 6), listOf(7, 8, 9)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Dimens.PinKeyGapH)) {
                row.forEach { digit -> DigitKey(digit, enabled, onDigit) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Dimens.PinKeyGapH)) {
            if (onBiometric != null) {
                IconKey(
                    iconRes = R.drawable.ic_fingerprint_outlined,
                    description = stringResource(R.string.pin_key_biometric),
                    enabled = biometricEnabled,
                    onClick = onBiometric,
                )
            } else {
                Box(Modifier.size(Dimens.PinKeySize))
            }
            DigitKey(0, enabled, onDigit)
            IconKey(
                iconRes = R.drawable.ic_backspace_outlined,
                description = stringResource(R.string.pin_key_backspace),
                enabled = enabled,
                onClick = onBackspace,
            )
        }
    }
}

@Composable
private fun DigitKey(digit: Int, enabled: Boolean, onDigit: (Int) -> Unit) {
    KeyBase(enabled = enabled, outlined = true, onClick = { onDigit(digit) }) {
        Text(
            text = digit.toString(),
            style = PinKeyDigit,
            color = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun IconKey(iconRes: Int, description: String, enabled: Boolean, onClick: () -> Unit) {
    KeyBase(enabled = enabled, outlined = false, onClick = onClick) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = description,
            modifier = Modifier.size(Dimens.IconSize),
            tint = if (enabled) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun KeyBase(
    enabled: Boolean,
    outlined: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val base = Modifier
        .size(Dimens.PinKeySize)
        .clip(CircleShape)
    Box(
        modifier = (if (outlined) base.border(Dimens.Divider, MaterialTheme.colorScheme.outline, CircleShape) else base)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.KeyboardTap)
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun PinPadPreview() {
    PasswordStorageTheme {
        Box(Modifier.background(MaterialTheme.colorScheme.background)) {
            PinPad(onDigit = {}, onBackspace = {}, enabled = true, onBiometric = {})
        }
    }
}

@Preview(name = "Disabled (lockout)")
@Composable
private fun PinPadDisabledPreview() {
    PasswordStorageTheme(darkTheme = true) {
        Box(Modifier.background(MaterialTheme.colorScheme.background)) {
            PinPad(onDigit = {}, onBackspace = {}, enabled = false)
        }
    }
}
