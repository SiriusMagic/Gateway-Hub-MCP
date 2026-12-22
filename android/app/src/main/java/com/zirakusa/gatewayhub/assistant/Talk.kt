package com.zirakusa.gatewayhub.assistant

import android.content.res.Resources
import com.zirakusa.gatewayhub.R
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** The words of each answer and the names of the actions, from the app's texts (what is written is also what is said). */
object Talk {
    fun text(r: Reply, res: Resources, locale: Locale = Locale.getDefault()): String {
        val a = r.args
        val head = when (r.say) {
            Say.OPENING -> res.getString(R.string.say_opening, a[0])
            Say.NOT_INSTALLED -> res.getString(R.string.say_not_installed, a[0])
            Say.PLAYING -> res.getString(R.string.say_playing)
            Say.CLOSING -> res.getString(R.string.say_closing, a[0])
            Say.PLAYING_IN -> res.getString(R.string.say_playing_in, a[0])
            Say.PLAYING_QUERY_IN -> res.getString(R.string.say_playing_query_in, a[1], a[0])
            Say.SEARCHING_IN -> res.getString(R.string.say_searching_in, a[1], a[0])
            Say.PLAYING_QUERY -> res.getString(R.string.say_playing_query, a[0])
            Say.RECOMMENDED -> res.getString(R.string.say_recommended)
            Say.MEDIA_DONE -> res.getString(when (MediaKey.valueOf(a[0])) { MediaKey.PAUSE -> R.string.say_paused; MediaKey.RESUME -> R.string.say_resumed
                MediaKey.NEXT -> R.string.say_next; MediaKey.PREVIOUS -> R.string.say_previous; MediaKey.RESTART -> R.string.say_restart })
            Say.ALARM_SET -> res.getString(R.string.say_alarm, "%d:%02d".format(a[0].toInt(), a[1].toInt()))
            Say.TIMER_SET -> res.getString(R.string.say_timer, duration(a[0].toInt(), res))
            Say.CALLING -> res.getString(R.string.say_calling, a[0])
            Say.CONFIRM_CALL -> res.getString(R.string.say_confirm_call, a[0])
            Say.CONFIRM_SPEAKER_CALL -> res.getString(R.string.say_confirm_speaker_call, a[0])
            Say.CALL_SPEAKER_MANUAL -> res.getString(R.string.say_call_speaker_manual)
            Say.CALL_STARTED -> res.getString(R.string.say_call_started, a[0])
            Say.NEED_CALL_PERMISSION -> res.getString(R.string.say_need_call_permission)
            Say.CALCULATED -> res.getString(R.string.say_calculated, a[0])
            Say.MATH_ERROR -> res.getString(R.string.say_math_error)
            Say.WEB_OPENED -> res.getString(R.string.say_web_opened, a[0])
            Say.WEB_QUERY -> res.getString(R.string.say_web_query)
            Say.WEB_UNAVAILABLE -> res.getString(R.string.say_web_unavailable)
            Say.QUICK -> res.getString(when (a[0]) {
                "image_unavailable" -> R.string.say_image_unavailable
                else -> R.string.say_only_tasks
            })
            Say.MESSAGING -> res.getString(R.string.say_messaging, a[0])
            Say.ASK_CALL_CONTACT -> res.getString(R.string.say_ask_call_contact)
            Say.NO_CONTACT -> res.getString(R.string.say_no_contact, a[0])
            Say.NEED_CONTACTS -> res.getString(R.string.say_need_contacts)
            Say.TIME -> res.getString(R.string.say_time, "%d:%02d".format(a[0].toInt(), a[1].toInt()))
            Say.DATE -> res.getString(R.string.say_date, DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale).format(LocalDate.parse(a[0])))
            Say.SUMMARY -> a[0]
            Say.NOTHING_TODAY -> a[0].ifBlank { res.getString(R.string.say_nothing_today) }
            Say.NOT_UNDERSTOOD -> res.getString(R.string.say_not_understood)
            Say.UNKNOWN_APP -> res.getString(R.string.say_unknown_app, a[0])
            Say.FAILED -> res.getString(R.string.say_failed, a[0])
            Say.COUNTING -> res.getString(R.string.say_counting)
            Say.VOLUME_SET -> when (a.getOrNull(1)) {
                Categories.MUSICA -> res.getString(R.string.say_volume_music, a[0].toInt())
                Categories.VIDEO -> res.getString(R.string.say_volume_video, a[0].toInt())
                else -> res.getString(R.string.say_volume, a[0].toInt())
            }
            Say.ANSWERED -> res.getString(R.string.say_answered)
            Say.HUNG_UP -> res.getString(R.string.say_hung_up)
            Say.NO_CALL -> res.getString(R.string.say_no_call)
            Say.NEED_PHONE -> res.getString(R.string.say_need_phone)
            Say.NOTED -> res.getString(R.string.say_noted, a[0])
            Say.TOOL_RESULT, Say.GENERATED -> a[0]
            Say.CONFIRM -> a[0] + " " + res.getString(R.string.say_confirm_hint)
            Say.CANCELLED -> res.getString(R.string.say_cancelled)
            Say.NOT_PLAYING -> res.getString(R.string.say_not_playing, a[0])
            Say.TOOL_OFF -> res.getString(R.string.say_tool_off, a[0])
            Say.TOOL_OLD -> res.getString(R.string.say_tool_old, a[0])
            Say.TOOL_ERROR -> res.getString(R.string.say_tool_error, a[0], a[1])
            Say.TORCH_ON -> res.getString(R.string.say_torch_on)
            Say.TORCH_OFF -> res.getString(R.string.say_torch_off)
            Say.SCREEN_OFF -> res.getString(R.string.say_screen_off)
            Say.SCREENSHOT -> res.getString(R.string.say_screenshot)
            Say.SECURITY -> res.getString(R.string.say_security)
            Say.OPEN_PAGE -> res.getString(R.string.say_open_page)
            Say.REMEMBERED -> res.getString(R.string.say_remembered, a[0])
            Say.MEMORY_FULL -> res.getString(R.string.say_memory_full)
            Say.BRIGHTNESS_SET -> res.getString(R.string.say_brightness, a[0].toInt())
            Say.NEED_ACCESSIBILITY -> res.getString(R.string.say_need_accessibility)
            Say.NEED_WRITE_SETTINGS -> res.getString(R.string.say_need_write_settings)
            Say.UNDONE -> when (a[0]) {
                Action.VOLUME.name -> res.getString(R.string.say_undone_volume, a[1].toInt())
                Action.BRIGHTNESS.name -> res.getString(R.string.say_undone_brightness, a[1].toInt())
                else -> res.getString(if (a[1] == "1") R.string.say_torch_on else R.string.say_torch_off)
            }
            Say.NOTHING_TO_UNDO -> res.getString(R.string.say_nothing_to_undo)
        }
        return (listOf(head) + r.lines + listOfNotNull(r.volume?.let { res.getString(R.string.say_volume, it) }))
            .filter { it.isNotBlank() }.joinToString("\n")
    }

    private fun duration(s: Int, res: Resources) = when {
        s >= 3600 && s % 3600 == 0 -> res.getQuantityString(R.plurals.hours, s / 3600, s / 3600)
        s >= 60 && s % 60 == 0 -> res.getQuantityString(R.plurals.minutes, s / 60, s / 60)
        s >= 60 -> "%d:%02d".format(s / 60, s % 60)
        else -> res.getQuantityString(R.plurals.seconds, s, s)
    }

    fun label(a: Action, res: Resources) = res.getString(when (a) {
        Action.PLAY_MUSIC -> R.string.do_music; Action.PLAY_RECOMMENDED -> R.string.do_recommended; Action.MEDIA -> R.string.do_media
        Action.ALARM -> R.string.do_alarm; Action.TIMER -> R.string.do_timer; Action.CALL -> R.string.do_call; Action.MESSAGE -> R.string.do_message
        Action.WEATHER -> R.string.do_weather; Action.AGENDA -> R.string.do_agenda; Action.TODAY -> R.string.do_today; Action.TIME -> R.string.do_time
        Action.DATE -> R.string.do_date; Action.PHOTO -> R.string.do_photo; Action.SCAN -> R.string.do_scan; Action.SPEED -> R.string.do_speed
        Action.COUNT -> R.string.do_count; Action.VOLUME -> R.string.do_volume; Action.ANSWER -> R.string.do_answer; Action.HANG_UP -> R.string.do_hang_up; Action.NOTE -> R.string.do_note; Action.TORCH -> R.string.do_torch; Action.TOOL -> R.string.do_tool; Action.OPEN -> R.string.do_open; Action.CLOSE -> R.string.do_close; Action.UNKNOWN -> R.string.do_unknown
        Action.CALL_SPEAKER -> R.string.do_call_speaker
        Action.SCREEN_OFF -> R.string.do_screen_off; Action.SCREENSHOT -> R.string.do_screenshot; Action.BRIGHTNESS -> R.string.do_brightness
        Action.SECURITY -> R.string.do_security
        Action.ARKA_PAGE -> R.string.do_arka_page
        Action.REMEMBER -> R.string.do_remember
        Action.UNDO -> R.string.do_undo
        Action.CALCULATE -> R.string.do_calculate; Action.WEB_SEARCH -> R.string.do_web_search
        Action.PHONE_MCP -> R.string.phone_mcp_title; Action.CHAT -> R.string.local_chat; Action.HUB -> R.string.local_hub
    })
}
