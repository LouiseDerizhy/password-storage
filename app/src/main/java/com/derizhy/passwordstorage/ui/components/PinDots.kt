package com.derizhy.passwordstorage.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.IntOffset
import com.derizhy.passwordstorage.R
import com.derizhy.passwordstorage.ui.theme.Dimens
import com.derizhy.passwordstorage.ui.theme.Motion
import com.derizhy.passwordstorage.ui.theme.PasswordStorageTheme
import kotlin.math.roundToInt

/**
 * Eight 12dp dots: filled = textPrimary, empty = outline border. Each change of [shakeKey] (> 0)
 * plays a 200 ms horizontal shake with a REJECT haptic (wrong PIN). TalkBack hears "N of 8 digits entered", never digits.
 */
@Composable
public fun PinDots(
    filled: Int,
    shakeKey: Int,
    modifier: Modifier = Modifier,
    total: Int = PinBuffer.PIN_LENGTH,
) {
    val offset = remember { Animatable(0f) }
    val shakePx = with(LocalDensity.current) { Dimens.PinShakeOffset.toPx() }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(shakeKey) {
        if (shakeKey == 0) return@LaunchedEffect
        haptics.performHapticFeedback(HapticFeedbackType.Reject)
        offset.snapTo(0f)
        offset.animateTo(
            targetValue = 0f,
            animationSpec = keyframes {
                durationMillis = Motion.SHAKE_MILLIS
                -shakePx at Motion.SHAKE_MILLIS / 5
                shakePx at Motion.SHAKE_MILLIS * 2 / 5
                -shakePx / 2 at Motion.SHAKE_MILLIS * 3 / 5
                shakePx / 2 at Motion.SHAKE_MILLIS * 4 / 5
            },
        )
    }
    val description = pluralStringResource(R.plurals.pin_dots_description, total, filled, total)
    val filledColor = MaterialTheme.colorScheme.onBackground
    val emptyBorder = MaterialTheme.colorScheme.outline
    Row(
        modifier = modifier
            .offset { IntOffset(offset.value.roundToInt(), 0) }
            .clearAndSetSemantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            },
        horizontalArrangement = Arrangement.spacedBy(Dimens.PinDotGap),
    ) {
        repeat(total) { index ->
            val dot = Modifier.size(Dimens.PinDotSize)
            Box(
                if (index < filled) {
                    dot.background(filledColor, CircleShape)
                } else {
                    dot.border(Dimens.Divider, emptyBorder, CircleShape)
                },
            )
        }
    }
}

@PreviewLightDark
@Preview(name = "Font scale 2.0", fontScale = 2f)
@Composable
private fun PinDotsPreview() {
    PasswordStorageTheme {
        Box(Modifier.background(MaterialTheme.colorScheme.background)) {
            PinDots(filled = 3, shakeKey = 0)
        }
    }
}
