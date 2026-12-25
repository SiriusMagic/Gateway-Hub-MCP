package com.zirakusa.arkaservidor.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Los colores de Arka 2 (de PocketPal, MIT). */
@Composable
fun Tema(oscuro: Boolean = isSystemInDarkTheme(), que: @Composable () -> Unit) = MaterialTheme(
    if (oscuro) darkColorScheme(primary = Color(0xFFDADDE6), onPrimary = Color(0xFF26282C), secondary = Color(0xFF95ABE6), background = Color.Black, onBackground = Color.White,
        surface = Color(0xFF0E0E0E), onSurface = Color(0xFFE2E2E2), surfaceContainer = Color(0xFF17181A), surfaceContainerHigh = Color(0xFF1E1F22), onSurfaceVariant = Color(0xFFB9BAC0),
        error = Color(0xFFFF8A6B), onError = Color.Black, outline = Color(0xFF6E6F75), outlineVariant = Color(0xFF34353A), secondaryContainer = Color(0xFF2A2C31), onSecondaryContainer = Color(0xFFE0E0E0))
    else lightColorScheme(primary = Color(0xFF333333), onPrimary = Color.White, secondary = Color(0xFF1E4DF6), background = Color.White, onBackground = Color(0xFF111111),
        surface = Color(0xFFF9FAFB), onSurface = Color(0xFF333333), surfaceContainer = Color(0xFFF9FAFB), surfaceContainerHigh = Color(0xFFF3F4F6), onSurfaceVariant = Color(0xFF5E5F63),
        error = Color(0xFFC23A17), onError = Color.White, outline = Color(0xFF85868A), outlineVariant = Color(0xFFE2E3E6), secondaryContainer = Color(0xFFE9EAEE), onSecondaryContainer = Color(0xFF333333)),
    content = que,
)

val Verde = Color(0xFF1E9E4F)
val Ambar = Color(0xFFD98A00)
