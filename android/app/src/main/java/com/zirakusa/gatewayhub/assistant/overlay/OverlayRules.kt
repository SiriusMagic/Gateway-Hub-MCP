package com.zirakusa.gatewayhub.assistant.overlay

import com.zirakusa.gatewayhub.assistant.Say
import com.zirakusa.gatewayhub.assistant.Turn
import kotlin.math.sqrt

/** What the floating bubble shows: listening (with the words as they come), thinking, the answer, or a problem. */
enum class Phase { LISTENING, PROCESSING, ANSWER, ERROR }

/** What the bubble does once an order was answered. */
enum class Next {
    /** Done: the answer stays a moment and the bubble fades out. */
    CLOSE,
    /** Lucía asked «¿…?»: she listens again for the «sí» (or a call's yes/no, or the person's name). */
    LISTEN_AGAIN,
    /** Something only the full screen can do (a permission, counting): Lucía opens with the same words. */
    OPEN_LUCIA,
    /** Not understood: the bubble says so, with «Reintentar» and «Abrir Lucía». */
    ERROR,
}

/**
 * The bubble's rules, apart from Android so they are tested: what follows an answer, how long it stays on screen, and how
 * the orb answers the voice's loudness (smoothed, so it breathes instead of flickering). Pure.
 */
object OverlayRules {
    /** Answers that need the full screen: a permission dialog, Android's settings, the counting screen or «Puertos». */
    private val needScreen = setOf(Say.NEED_CONTACTS, Say.NEED_PHONE, Say.NEED_CALL_PERMISSION, Say.NEED_ACCESSIBILITY,
        Say.NEED_WRITE_SETTINGS, Say.COUNTING, Say.SECURITY)

    fun after(turn: Turn, asking: Boolean, askingToCall: Boolean): Next = when {
        turn.reply.say == Say.NOT_UNDERSTOOD || turn.reply.say == Say.UNKNOWN_APP -> Next.ERROR
        turn.reply.say in needScreen -> Next.OPEN_LUCIA
        askingToCall || turn.reply.asksCallName || asking -> Next.LISTEN_AGAIN
        else -> Next.CLOSE
    }

    /** How long the answer stays before the bubble closes: long enough to read it, never forever. A screenshot: at once. */
    fun closeDelay(answer: String, say: Say? = null): Long =
        if (say == Say.SCREENSHOT) 0L else (1_400L + answer.length * 45L).coerceIn(1_800L, 6_000L)

    /**
     * The orb's loudness, 0–1, from the recognizer's level (0–1, linear): a square root so a quiet voice still shows and
     * a shout does not saturate, eased towards the new value ([smooth] is the share kept).
     */
    fun loudness(previous: Float, level: Float, smooth: Float = 0.7f): Float =
        previous * smooth + sqrt(level.coerceIn(0f, 1f)) * (1 - smooth)

    /** How far the bubble may be dragged up from the bottom (px), as a share of the screen. */
    fun dragLimit(screenHeight: Int) = (screenHeight * 0.45f).toInt()
}
