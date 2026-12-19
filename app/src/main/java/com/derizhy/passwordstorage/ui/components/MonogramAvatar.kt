package com.derizhy.passwordstorage.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme

/**
 * 40dp outlined circle with the first letter of [text], uppercase. The same style for every entry
 * (no per-brand colors, no logos). Decorative: the row's text already names the service.
 */
@Composable
public fun MonogramAvatar(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(Dimens.MonogramSize)
            .border(Dimens.Divider, MaterialTheme.colorScheme.outline, CircleShape)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = monogramOf(text),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
    }
}

/** First code point (not just the first char, so surrogate pairs stay whole), uppercased. */
internal fun monogramOf(text: String): String {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return ""
    val end = trimmed.offsetByCodePoints(0, 1)
    return trimmed.substring(0, end).uppercase()
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun MonogramAvatarPreview() {
    PasswordStorageTheme { MonogramAvatar("google") }
}
