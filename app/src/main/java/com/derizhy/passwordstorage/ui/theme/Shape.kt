package com.derizhy.passwordstorage.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// ui-design.md: 12dp fields/cards/dialogs, 16dp FAB, full circle for monogram & PIN keys.
// M3 slot usage: extraSmall = outlined text fields, medium = cards, large = FAB, extraLarge = dialogs.
internal val VaultShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(12.dp),
)

/** Spacing and size tokens (4dp grid). Use these instead of inline dp values in screens. */
public object Dimens {
    public val Grid: Dp = 4.dp
    public val ScreenPaddingH: Dp = 20.dp
    public val ListRowHeight: Dp = 64.dp
    public val ListDividerInset: Dp = 72.dp
    public val Divider: Dp = 1.dp
    public val MonogramSize: Dp = 40.dp
    public val PinKeySize: Dp = 72.dp
    public val PinDotSize: Dp = 12.dp
    public val FabMargin: Dp = 16.dp
    public val IconSize: Dp = 24.dp
    public val EmptyStateIconSize: Dp = 48.dp
    public val MinTouchTarget: Dp = 48.dp
    public val PinDotGap: Dp = 16.dp
    public val PinKeyGapH: Dp = 24.dp
    public val PinKeyGapV: Dp = 16.dp
    public val PinShakeOffset: Dp = 12.dp
    public val SectionGap: Dp = 32.dp
    public val MessageMinHeight: Dp = 48.dp
    public val ScreenTransitionSlide: Dp = 8.dp
}

/** ui-design.md motion: subtle, 150–250 ms. */
public object Motion {
    public const val SHAKE_MILLIS: Int = 200
    public const val SHORT_MILLIS: Int = 200
    public const val DRAG_LIFT_MILLIS: Int = 150
}
