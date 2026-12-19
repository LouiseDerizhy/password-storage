package com.derizhy.passwordstorage.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme
import com.derizhy.passwordstorage.ui.theme.VaultTheme

/**
 * One-of-N choice (Settings → Appearance): a 1dp-outlined `surface` track, 12dp radius; the selected
 * option is filled with `accent` and its label uses `onAccent`. Each option is a full-height ≥ 48dp
 * radio button for TalkBack; labels wrap at large font scales instead of clipping.
 */
@Composable
public fun <T> SegmentedChoice(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = VaultTheme.colors
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(Dimens.Divider, colors.outline, shape)
            .padding(Dimens.Grid)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Grid),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = Dimens.MinTouchTarget)
                    .clip(MaterialTheme.shapes.small)
                    .background(if (isSelected) colors.accent else colors.surface)
                    .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(option) }
                    .padding(horizontal = Dimens.Grid * 2, vertical = Dimens.Grid * 2),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label(option),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (isSelected) colors.onAccent else colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@PreviewLightDark
@Composable
private fun SegmentedChoicePreview() {
    PasswordStorageTheme {
        SegmentedChoice(options = listOf("System", "Light", "Dark"), selected = "Light", label = { it }, onSelect = {})
    }
}
