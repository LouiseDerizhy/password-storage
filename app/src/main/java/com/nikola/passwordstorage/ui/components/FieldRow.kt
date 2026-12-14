package com.nikola.passwordstorage.ui.components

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
import com.nikola.passwordstorage.R
import com.nikola.passwordstorage.ui.theme.Dimens
import com.nikola.passwordstorage.ui.theme.MonoBody
import com.nikola.passwordstorage.ui.theme.PasswordStorageTheme

/** 12 fixed dots, whatever the password's length (ui-design.md: don't leak the length). */
public const val MASKED_PASSWORD: String = "••••••••••••"

/**
 * Detail screen field: Caption label above a Body value, copy button on the right. For the
 * password, pass [masked] + [onToggleReveal] to add the eye toggle; masked text is never the value.
 */
@Composable
public fun DetailFieldRow(
    label: String,
    value: String,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier,
    masked: Boolean = false,
    onToggleReveal: (() -> Unit)? = null,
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
                val hidden = stringResource(R.string.detail_password_hidden)
                Text(
                    text = MASKED_PASSWORD,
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
                    contentDescription = stringResource(
                        if (masked) R.string.detail_show_password else R.string.detail_hide_password,
                    ),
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

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun DetailFieldRowPreview() {
    PasswordStorageTheme {
        Column {
            DetailFieldRow(label = "Email", value = "someone@example.com", onCopy = {})
            DetailFieldRow(label = "Password", value = "", onCopy = {}, masked = true, onToggleReveal = {})
            DetailFieldRow(label = "Password", value = "  c0rrect horse ", onCopy = {}, onToggleReveal = {})
        }
    }
}
