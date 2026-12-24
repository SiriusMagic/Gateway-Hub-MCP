package com.zirakusa.gatewayhub.assistant.asr

/**
 * How long Lucía waits once the person is quiet, and whether the last pass is the precise one (beam search, whole audio
 * context). [QUICK] is the old way (0.7 s, quick pass); [NORMAL] gives a pause to think and a better Spanish; [PATIENT]
 * is for people who speak slowly or with long pauses.
 */
enum class ListenPace(val pauseMs: Int, val precise: Boolean) {
    QUICK(700, false), NORMAL(1_200, true), PATIENT(2_000, true);

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name } ?: NORMAL
    }
}
