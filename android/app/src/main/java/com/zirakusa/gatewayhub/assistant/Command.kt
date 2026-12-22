package com.zirakusa.gatewayhub.assistant

/** What the user asked for. Each one is a node of the brain's graph. */
enum class Action {
    PLAY_MUSIC, PLAY_RECOMMENDED, MEDIA, ALARM, TIMER, CALL, CALL_SPEAKER, MESSAGE, WEATHER, AGENDA, TODAY, TIME, DATE, PHOTO, SCAN, SPEED, COUNT, VOLUME, ANSWER, HANG_UP, NOTE, TORCH, SCREEN_OFF, SCREENSHOT, BRIGHTNESS, SECURITY, ARKA_PAGE, REMEMBER, UNDO, TOOL, OPEN, CLOSE, CHAT, CALCULATE, WEB_SEARCH, HUB, PHONE_MCP, UNKNOWN
}

/** Media buttons, for any player. */
/** [RESTART]: the song again from the start. */
enum class MediaKey { PAUSE, RESUME, NEXT, PREVIOUS, RESTART }

/** One understood order: the action and its pieces («hour», «minute», «seconds», «who», «text», «query», «app», «key», «title», «volume» 0–100 or «volume_step» up/down, said with any order; «brightness» 0–100 or «brightness_step» up/down). */
/**
 * Who an order comes from: the person's own words ([PERSON]: the rules, or a phrase they taught with a tap) or a model
 * ([MODEL]: the phone's model, or a rule it learned). Brain asks «¿…?» before what a model may not do alone.
 */
enum class Origin { PERSON, MODEL;
    companion object {
        fun of(source: TurnSource) = if (source == TurnSource.RULE || source == TurnSource.HUMAN) PERSON else MODEL
    }
}

data class Command(val action: Action, val slots: Map<String, String> = emptyMap(), val origin: Origin = Origin.PERSON) {
    operator fun get(key: String) = slots[key]
    fun int(key: String) = slots[key]?.toIntOrNull()
}
