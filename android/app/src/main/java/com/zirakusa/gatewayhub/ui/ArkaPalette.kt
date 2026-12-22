// Adaptado de PocketPal (MIT): colour tokens of src/theme/tokens/colors.ts. Copyright (c) 2024 Asghar Ghorbani.
// See assets/licenses/PocketPal.txt.
package com.zirakusa.gatewayhub.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.core.content.edit

/** «Apariencia»: follow the phone, or always light or dark. */
enum class Appearance { SYSTEM, LIGHT, DARK;
    fun dark(system: Boolean) = when (this) { SYSTEM -> system; LIGHT -> false; DARK -> true }
}

/** The chosen [Appearance] (kept in the assistant's preferences) and the one being drawn now ([dark]). */
object ArkaAppearance {
    var mode by mutableStateOf(Appearance.SYSTEM)
        private set
    /** Set by [HubTheme] before anything is drawn; plain on purpose (the theme redraws everything when it changes). */
    @Volatile var dark = true
        internal set

    fun load(context: Context) {
        val saved = context.getSharedPreferences("assistant", Context.MODE_PRIVATE).getString(KEY, null)
        mode = Appearance.entries.firstOrNull { it.name == saved } ?: Appearance.SYSTEM
    }

    fun choose(context: Context, value: Appearance) {
        mode = value
        context.getSharedPreferences("assistant", Context.MODE_PRIVATE).edit { putString(KEY, value.name) }
    }

    private const val KEY = "appearance"
}

/**
 * Arka's palette since 1.0: PocketPal's tokens, almost monochrome (graphite on white, greyish lavender on pure black),
 * colour only for states and reasoning. The names are Arka's old ones so every screen follows: [Gold] is the primary
 * colour and [Background] doubles as the ink written on it, in both modes.
 */
object HubColors {
    private fun pick(light: Long, dark: Long) = Color(if (ArkaAppearance.dark) dark else light)

    /** background: the deepest layer and the ink on the primary colour. */
    val Background get() = pick(0xFFFFFFFF, 0xFF000000)
    /** surface: cards, sheets, the input panel. */
    val Card get() = pick(0xFFF9FAFB, 0xFF0E0E0E)
    /** One step above: menus, the selected row, the person's bubble. */
    val Raised get() = pick(0xFFF2F2F2, 0xFF212121)
    val Text get() = pick(0xFF333333, 0xFFE2E2E2)
    /** Secondary text (onSurface at about half; a little darker than PocketPal's 50 % so it stays legible). */
    val Muted get() = pick(0xFF6E6E70, 0xFF8E8E92)
    val Line get() = pick(0xFFE4E4E6, 0xFF2E2E2E)
    /** primary. Kept as «Gold» so the whole app follows. */
    val Gold get() = pick(0xFF333333, 0xFFDADDE6)
    val Accent get() = Gold
    /** secondary: links and the second tone. */
    val Cyan get() = pick(0xFF1E4DF6, 0xFF95ABE6)
    /** A warm touch (the orb, a badge): the «audio» icon colour. */
    val Amber get() = pick(0xFFF97316, 0xFFFDBA74)
    /** «Cargado» / ready. */
    val Good get() = pick(0xFF1E9E4F, 0xFF34C768)
    val Bad get() = Color(0xFFFF653F)

    val UserBubble get() = pick(0xFFF2F2F2, 0xFF212121)
    val Menu get() = pick(0xFFF9FAFB, 0xFF2A2A2A)
    val ReasoningBack get() = pick(0xFFF0F5FA, 0xFF142E4D)
    val ReasoningText get() = pick(0xFF0A5999, 0xFF6ABAFF)
    val ReasoningLine get() = if (ArkaAppearance.dark) Color(0x994A8CC7) else Color(0x660A5999)
    /** The soft primary button (Load): background, border, text. */
    val SoftBack get() = pick(0xFFEFF6FF, 0xFF0F1629)
    val SoftLine get() = pick(0xFFBFDBFF, 0xFF192645)
    val SoftText get() = pick(0xFF1447E6, 0xFF93C5FD)
    /** The «ready / download» button: background, border, text. */
    val ReadyBack get() = pick(0xFFECFDF5, 0xFF0A1F17)
    val ReadyLine get() = pick(0xFFBBF7D0, 0xFF143D2D)
    val ReadyText get() = pick(0xFF047857, 0xFF34D399)
    /** Model kinds: text, vision, audio. */
    val KindText get() = pick(0xFF3B82F6, 0xFF93C5FD)
    val KindVision get() = pick(0xFF9810FA, 0xFFC4B5FD)
    val Progress get() = Color(0xFF7C8E8A)
    val Track get() = pick(0xFFF3F2F2, 0xFF2A2928)

    /** The main buttons and the «Nuevo chat» pill: flat primary (it was a gradient). */
    val Current: Brush get() = SolidColor(Gold)
    val Backdrop: Brush get() = SolidColor(Background)
    /** The 1 dp outline of cards and panels. */
    val Rim: Brush get() = SolidColor(Line)
}
