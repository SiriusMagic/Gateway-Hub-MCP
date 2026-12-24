package com.zirakusa.gatewayhub.assistant.local

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import com.zirakusa.gatewayhub.R

/**
 * What an app says of its «Conexión IPC con Gateway Hub» («status», «connect»). Two channels live together: the older
 * one only says on or off and Arka may switch it on; the strict one ([personOnly], from SMS 1.0.2) is switched on by the
 * person inside the app, for some [days]. All of it is another app's data: checked, cut short and only ever shown.
 */
data class ChannelState(
    /** null: the app does not say. */
    val on: Boolean?,
    val personOnly: Boolean = false,
    /** For how many days the person allowed it. */
    val days: Int? = null,
    /** What was left (ms) when it answered, and when it ends by this phone's clock. */
    val left: Long? = null, val until: Long? = null,
    val why: Why? = null,
    /** Where the person switches it on, in the app's words. */
    val where: String = "",
    val message: String = "",
) {
    /** Why it is off. */
    enum class Why(val label: Int) {
        NEVER(R.string.channel_why_never), PERSON(R.string.channel_why_person), ARKA(R.string.channel_why_arka),
        EXPIRED(R.string.channel_why_expired), CLOCK(R.string.channel_why_clock), UPDATED(R.string.channel_why_updated)
    }

    companion object {
        const val MAX_WHERE = 120
        const val MAX_MESSAGE = 200
        /** In the app's own start intent: it opens on that page. It only shows it; nothing is switched. */
        const val OPEN = "com.zirakusa.familia.hub.OPEN"
        private const val DAY = 24 * 60 * 60_000L
        private const val MAX_DAYS = 31
        private const val SLACK = 10 * 60_000L

        fun of(b: Bundle?, now: Long = System.currentTimeMillis()): ChannelState = runCatching {
            if (b == null) return ChannelState(null)
            val on = if (b.containsKey("enabled")) b.getBoolean("enabled") else if (b.containsKey("remote")) b.getBoolean("remote") else null
            val left = b.getLong("left").takeIf { on == true && it in 1..MAX_DAYS * DAY }
            ChannelState(on, b.getBoolean("person_only") || b.getString("error") == "NEEDS_PERSON",
                b.getInt("days").takeIf { on == true && it in 1..MAX_DAYS }, left,
                // A date that doesn't fit what is left is not shown as said.
                left?.let { l -> b.getLong("until").takeIf { it in now + l - SLACK..now + l + SLACK } ?: (now + l) },
                b.getString("why")?.let { w -> Why.entries.firstOrNull { it.name == w } }.takeIf { on != true },
                text(b.getString("where"), MAX_WHERE), text(b.getString("message"), MAX_MESSAGE))
        }.getOrDefault(ChannelState(null))

        /** Another app's words in one line: no control or text-turning signs, and never longer than [max]. */
        fun text(said: String?, max: Int): String = said.orEmpty().take(max * 4)
            .filterNot { it.category == CharCategory.FORMAT || it.category == CharCategory.SURROGATE || it.category == CharCategory.PRIVATE_USE }
            .map { if (it.isISOControl() || it.isWhitespace()) ' ' else it }.joinToString("")
            .replace(Regex(" {2,}"), " ").trim().let { if (it.length > max) it.take(max - 1) + "…" else it }

        /** Opens [packageName] where the person switches the channel on; only an app with Arka's own signature. */
        fun open(context: Context, packageName: String): Boolean = runCatching {
            val pm = context.packageManager
            if (pm.checkSignatures(context.packageName, packageName) != PackageManager.SIGNATURE_MATCH) return false
            val start = pm.getLaunchIntentForPackage(packageName)?.takeIf { it.component?.packageName == packageName } ?: return false
            context.startActivity(start.putExtra(OPEN, true)); true
        }.getOrDefault(false)
    }
}
