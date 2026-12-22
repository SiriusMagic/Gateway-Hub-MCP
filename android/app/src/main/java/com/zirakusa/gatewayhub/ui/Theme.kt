// Adaptado de PocketPal (MIT): src/theme/tokens/{typography,radius}.ts and src/utils/theme.ts. Copyright (c) 2024
// Asghar Ghorbani. See assets/licenses/PocketPal.txt. Fonts: Inter, Fraunces and JetBrains Mono (SIL OFL 1.1).
package com.zirakusa.gatewayhub.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.zirakusa.gatewayhub.R

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun variable(id: Int, weight: Int) =
    Font(id, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/** Inter for everything; Fraunces only for big headings; JetBrains Mono for code. */
val Inter = FontFamily(variable(R.font.inter, 400), variable(R.font.inter, 500), variable(R.font.inter, 600), variable(R.font.inter, 700))
val Fraunces = FontFamily(variable(R.font.fraunces, 500))
val Mono = FontFamily(variable(R.font.jetbrains_mono, 400), variable(R.font.jetbrains_mono, 500))

/**
 * Arka's theme (PocketPal's design, light and dark per [ArkaAppearance]): every Material role set from the tokens, so
 * menus, dialogs, switches and chips follow without each screen asking. Changing the mode redraws the whole tree.
 */
@Composable fun HubTheme(content: @Composable () -> Unit) {
    val dark = ArkaAppearance.mode.dark(isSystemInDarkTheme())
    ArkaAppearance.dark = dark
    val view = LocalView.current
    if (!LocalInspectionMode.current) SideEffect {
        (view.context as? Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
        }
    }
    val c = HubColors
    val base = if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = c.Gold, onPrimary = c.Background,
            primaryContainer = if (dark) androidx.compose.ui.graphics.Color(0xFF5B5E66) else androidx.compose.ui.graphics.Color(0xFFDEE0E6),
            onPrimaryContainer = if (dark) androidx.compose.ui.graphics.Color(0xFFDEE0E6) else androidx.compose.ui.graphics.Color(0xFF2D2F33),
            secondary = c.Cyan, onSecondary = c.Background,
            secondaryContainer = c.Raised, onSecondaryContainer = c.Text,
            tertiary = c.Amber, onTertiary = c.Background,
            background = c.Background, onBackground = c.Text,
            surface = c.Card, onSurface = c.Text,
            surfaceVariant = c.Raised, onSurfaceVariant = c.Muted,
            surfaceContainerLowest = c.Background, surfaceContainerLow = c.Card,
            surfaceContainer = c.Menu, surfaceContainerHigh = c.Menu, surfaceContainerHighest = c.Raised,
            surfaceBright = c.Raised, surfaceDim = c.Background,
            inverseSurface = c.Text, inverseOnSurface = c.Background, inversePrimary = c.Background,
            outline = c.Line, outlineVariant = c.Line,
            error = c.Bad, onError = androidx.compose.ui.graphics.Color.White,
            scrim = androidx.compose.ui.graphics.Color(0x40000000),
        ),
        typography = ArkaType,
        // PocketPal's radii: 4, 8, 12 (default), 16 (inputs), 20.
        shapes = Shapes(
            extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp),
            large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(20.dp),
        ),
    ) { key(dark) { content() } }
}

private fun inter(size: Int, line: Int, weight: Int) = TextStyle(fontFamily = Inter, fontSize = size.sp, lineHeight = line.sp,
    fontWeight = FontWeight(weight))

/** PocketPal's scale: body 16/24 and 14/20, ui 14/20 and 12/16 medium, titles 22/18/16 medium, H1 in Fraunces 36/50. */
private val ArkaType = Typography(
    displayLarge = TextStyle(fontFamily = Fraunces, fontSize = 36.sp, lineHeight = 50.sp, fontWeight = FontWeight.Medium),
    displayMedium = TextStyle(fontFamily = Fraunces, fontSize = 32.sp, lineHeight = 42.sp, fontWeight = FontWeight.Medium),
    displaySmall = TextStyle(fontFamily = Fraunces, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Medium),
    headlineLarge = inter(28, 36, 500), headlineMedium = inter(24, 32, 500), headlineSmall = inter(22, 28, 500),
    titleLarge = inter(22, 28, 500), titleMedium = inter(18, 24, 500), titleSmall = inter(16, 22, 500),
    bodyLarge = inter(16, 24, 400), bodyMedium = inter(14, 20, 400), bodySmall = inter(12, 16, 400),
    labelLarge = inter(14, 20, 500), labelMedium = inter(12, 16, 500), labelSmall = inter(11, 14, 400),
)
