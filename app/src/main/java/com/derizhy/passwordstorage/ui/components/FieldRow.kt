package com.derizhy.passwordstorage.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.MonoBody
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme

/** 12 fixed dots, whatever the password's length (ui-design.md: don't leak the length). */
public const val MASKED_PASSWORD: String = "••••••••••••"

/** 6 fixed dots, whatever the PIN's length (v3-features.md §1). */
public const val MASKED_PIN: String = "••••••"

/** A maskable value on the detail screen, with its fixed-length mask. */
public enum class SecretKind(public val mask: String) {
    PASSWORD(MASKED_PASSWORD),
    PIN(MASKED_PIN),
}

/**
 * Detail screen field: Caption label above a Body value, copy button on the right. For a secret,
 * pass [masked] + [onToggleReveal] (and [secret] for its mask and TalkBack labels) to add the eye
 * toggle; masked text is never the value.
 */
@Composable
public fun DetailFieldRow(
    label: String,
    value: String,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
    masked: Boolean = false,
    onToggleReveal: (() -> Unit)? = null,
    secret: SecretKind = SecretKind.PASSWORD,
) {
    val isPassword = onToggleReveal != null
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Dimens.ListRowHeight)
            .padding(horizontal = Dimens.ScreenPaddingH, vertical = Dimens.Grid * 2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dimens.Grid)) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (masked) {
                val hidden = stringResource(secret.hiddenRes())
                Text(
                    text = secret.mask,
                    style = MonoBody,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.semantics { contentDescription = hidden },
                )
            } else {
                // No long-press selection: copying goes only through the guarded copy button.
                DisableSelection {
                    Text(
                        text = value,
                        style = if (isPassword) MonoBody else MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            }
        }
        if (onToggleReveal != null) {
            IconButton(onClick = onToggleReveal) {
                Icon(
                    painter = painterResource(
                        if (masked) R.drawable.ic_visibility_outlined else R.drawable.ic_visibility_off_outlined,
                    ),
                    contentDescription = stringResource(if (masked) secret.showRes() else secret.hideRes()),
                    tint = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
        IconButton(onClick = onCopy) {
            Icon(
                painter = painterResource(R.drawable.ic_content_copy_outlined),
                contentDescription = stringResource(R.string.action_copy, label),
                tint = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@StringRes
internal fun SecretKind.showRes(): Int = when (this) {
    SecretKind.PASSWORD -> R.string.detail_show_password
    SecretKind.PIN -> R.string.detail_show_pin
}

@StringRes
internal fun SecretKind.hideRes(): Int = when (this) {
    SecretKind.PASSWORD -> R.string.detail_hide_password
    SecretKind.PIN -> R.string.detail_hide_pin
}

@StringRes
private fun SecretKind.hiddenRes(): Int = when (this) {
    SecretKind.PASSWORD -> R.string.detail_password_hidden
    SecretKind.PIN -> R.string.detail_pin_hidden
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun DetailFieldRowPreview() {
    PasswordStorageTheme {
        Column {
            DetailFieldRow(label = "Email", value = "someone@example.com", onCopy = {})
            DetailFieldRow(label = "Password", value = "", onCopy = {}, masked = true, onToggleReveal = {})
            DetailFieldRow(label = "Password", value = "  c0rrect horse ", onCopy = {}, onToggleReveal = {})
            DetailFieldRow(label = "PIN", value = "", onCopy = {}, masked = true, onToggleReveal = {}, secret = SecretKind.PIN)
            DetailFieldRow(label = "PIN", value = "0042", onCopy = {}, onToggleReveal = {}, secret = SecretKind.PIN)
        }
    }
}
