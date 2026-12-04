package com.zirakusa.gatewayhub.assistant

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import org.json.JSONObject

/** The microphone as Whisper wants it (16 kHz mono 16-bit) and the contacts' names, so «llama a Ana» finds Ana. */
object Mic {
    const val RATE = 16_000

    fun canListen(context: Context) = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // checked by canListen before every start
    fun microphone(): AudioRecord? = runCatching {
        val size = maxOf(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), RATE / 5 * 2)
        AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            .takeIf { it.state == AudioRecord.STATE_INITIALIZED }
    }.getOrNull()

    /**
     * The names of the contacts: from the phone with the permission, otherwise from Teléfono (it already has it), by each
     * first letter. Kept 10 minutes.
     */
    fun people(context: Context): List<String> {
        val permitted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        cached?.let { if (it.permitted == permitted && System.currentTimeMillis() - it.at < it.lifetime) return it.names }
        val names = if (permitted) runCatching {
            context.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY), null, null, null)?.use { c ->
                buildList { while (c.moveToNext() && size < 500) add(c.getString(0).orEmpty()) }
            }.orEmpty()
        }.getOrDefault(emptyList()) else fromPhoneApp(context)
        cached = ContactCache(System.currentTimeMillis(), permitted, names)
        return names
    }

    private data class ContactCache(val at: Long, val permitted: Boolean, val names: List<String>) {
        val lifetime = if (names.isEmpty()) 30_000L else 600_000L
    }
    @Volatile private var cached: ContactCache? = null

    private fun fromPhoneApp(context: Context): List<String> {
        val hands = AndroidHands(context.applicationContext)
        val phone = Catalog.byId("telefono")
        val names = LinkedHashSet<String>()
        for (letter in "abcdefghijklmnñopqrstuvwxyz") {
            val list = runCatching { hands.tool(phone, "contacts_search", JSONObject().put("query", letter.toString()).put("limit", 50)) }
                .getOrNull()?.optJSONArray("contacts") ?: if (letter == 'a') return emptyList() else continue
            for (i in 0 until list.length()) list.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let(names::add)
            if (names.size >= 500) break
        }
        return names.toList()
    }
}
