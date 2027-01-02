package com.derizhy.passwordstorage.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme
import com.derizhy.passwordstorage.ui.theme.VaultTheme

/**
 * One-of-N choice (Settings → Appearance): a 1dp-outlined `surface` track, 12dp radius; the selected
 * option is filled with `accent` and its label uses `onAccent`. Each option is a full-height ≥ 48dp
 * radio button for TalkBack. From 150% font scale the options are stacked, so words are not broken.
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
    val track = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(colors.surface)
        .border(Dimens.Divider, colors.outline, shape)
        .padding(Dimens.Grid)
        .selectableGroup()
    val gap = Arrangement.spacedBy(Dimens.Grid)
    val segment: @Composable (T, Modifier) -> Unit = { option, place ->
        val isSelected = option == selected
        Box(
            modifier = place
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
    if (LocalDensity.current.fontScale >= STACK_FONT_SCALE) {
        Column(modifier = track, verticalArrangement = gap) {
            options.forEach { segment(it, Modifier.fillMaxWidth()) }
        }
    } else {
        Row(modifier = track, horizontalArrangement = gap) {
            options.forEach { segment(it, Modifier.weight(1f)) }
        }
    }
}

private const val STACK_FONT_SCALE = 1.5f

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun SegmentedChoicePreview() {
    PasswordStorageTheme {
        SegmentedChoice(options = listOf("System", "Light", "Dark"), selected = "Light", label = { it }, onSelect = {})
    }
}
