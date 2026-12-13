package com.zirakusa.gatewayhub.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Arka's theme («Marea», see [HubColors]): every Material role set, so menus, dialogs, switches and chips take the new
 * look without each screen asking; generous rounded shapes; tight, confident headings.
 */
@Composable fun HubTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = HubColors.Gold, onPrimary = HubColors.Background,
        primaryContainer = HubColors.Gold.copy(alpha = 0.16f), onPrimaryContainer = HubColors.Gold,
        secondary = HubColors.Cyan, onSecondary = HubColors.Background,
        secondaryContainer = HubColors.Raised, onSecondaryContainer = HubColors.Text,
        tertiary = HubColors.Amber, onTertiary = HubColors.Background,
        background = HubColors.Background, onBackground = HubColors.Text,
        surface = HubColors.Card, onSurface = HubColors.Text,
        surfaceVariant = HubColors.Raised, onSurfaceVariant = HubColors.Muted,
        surfaceContainerLowest = HubColors.Background, surfaceContainerLow = HubColors.Card,
        surfaceContainer = HubColors.Card, surfaceContainerHigh = HubColors.Raised, surfaceContainerHighest = HubColors.Raised,
        surfaceBright = HubColors.Raised, surfaceDim = HubColors.Background,
        inverseSurface = HubColors.Text, inverseOnSurface = HubColors.Background, inversePrimary = HubColors.Background,
        outline = HubColors.Line, outlineVariant = HubColors.Line,
        error = HubColors.Bad, onError = HubColors.Background,
        scrim = HubColors.Background.copy(alpha = 0.7f),
    ),
    typography = ArkaType,
    shapes = Shapes(
        extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(20.dp),
        large = RoundedCornerShape(26.dp), extraLarge = RoundedCornerShape(32.dp),
    ),
    content = content,
)

/** Big, tight headings; calm body text. */
private val ArkaType = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.8).sp),
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        bodyLarge = bodyLarge.copy(lineHeight = 23.sp),
        labelLarge = TextStyle(fontWeight = FontWeight.Medium, fontSize = 15.sp, letterSpacing = 0.1.sp),
    )
}
