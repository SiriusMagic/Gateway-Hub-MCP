package com.zirakusa.gatewayhub.assistant

/**
 * What a press on the microphone does, for the three ways to talk to Arka at once:
 * - hold it: it listens while the finger is down and sends when it is lifted;
 * - tap it: it starts and keeps listening; the next tap sends what was heard;
 * - stop talking: the silence cut in [Ears] sends it by itself (any mode).
 * Pure, so the rules are tested on the JVM; [Action.NONE] means nothing to do.
 */
internal class MicGesture(private val holdMs: Long = 350) {
    enum class Action { NONE, START, FINISH }

    private var downAt = 0L
    private var pressStarted = false   // this press started the listening (so its lift may end it)
    private var latched = false        // a quick tap: listening goes on until the next tap

    /** A finger lands at [now]; [listening] is whether Arka is listening already. */
    fun down(now: Long, listening: Boolean): Action {
        downAt = now
        return when {
            listening && latched -> { latched = false; pressStarted = false; Action.FINISH }
            listening -> { pressStarted = false; Action.FINISH }
            else -> { latched = false; pressStarted = true; Action.START }
        }
    }

    /** The finger lifts at [now]: a long press sends, a quick one leaves the listening going. */
    fun up(now: Long): Action {
        if (!pressStarted) return Action.NONE
        pressStarted = false
        return if (now - downAt >= holdMs) Action.FINISH else { latched = true; Action.NONE }
    }
}
