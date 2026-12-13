package com.zirakusa.gatewayhub.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * «Marea», Arka's palette since 0.11: an abyss-dark night with a blue‑green undertone, a mint‑to‑cyan current as the
 * accent and one warm amber spark. No violet anywhere: every grey leans teal, never lilac.
 *
 * The names are the old ones on purpose, so every screen takes the new look at once: [Gold] is now the accent (mint),
 * and [Background] doubles as the ink written on it.
 */
object HubColors {
    /** The deepest layer and the ink on the accent. */
    val Background = Color(0xFF070B0D)
    /** Cards and sheets. */
    val Card = Color(0xFF10181C)
    /** One step above the cards: menus, popovers, the selected row. */
    val Raised = Color(0xFF18242A)
    val Text = Color(0xFFECF4F3)
    val Muted = Color(0xFF8FA3A6)
    val Line = Color(0xFF22323A)
    /** The accent (mint). Kept as «Gold» so the whole app follows. */
    val Gold = Color(0xFF5BF0C4)
    val Accent get() = Gold
    /** The second tone of the current (cyan). */
    val Cyan = Color(0xFF3CC8F0)
    /** The warm spark: only small touches (the orb, a badge). */
    val Amber = Color(0xFFFFB547)
    val Good = Color(0xFF7BE39A)
    val Bad = Color(0xFFFF7366)

    /** Mint → cyan: the user's bubble, the main buttons, «Nuevo chat». */
    val Current: Brush get() = Brush.linearGradient(listOf(Gold, Cyan))
    /** The screen's backdrop: a little lighter at the top, like water seen from below. */
    val Backdrop: Brush get() = Brush.verticalGradient(listOf(Color(0xFF0B1519), Background, Background))
    /** A hairline that catches the light at the top edge of glass surfaces. */
    val Rim: Brush get() = Brush.verticalGradient(listOf(Color(0x40BFFFF0), Color(0x14BFFFF0)))
}
