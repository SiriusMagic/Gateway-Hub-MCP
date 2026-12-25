package com.zirakusa.gatewayhub.assistant

import android.Manifest
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.view.KeyEvent
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.zirakusa.gatewayhub.Idioma.t

/**
 * The assistant's hands on Android. It speaks to the family apps with Android's standard orders (the same any assistant
 * uses: «poner alarma», «reproducir», «marcar») plus the family's own (FAMILIA.md §10), and falls back to opening the
 * app when an older version doesn't know the order yet. It places outgoing calls after Lucía has asked for confirmation.
 */
class AndroidHands(context: Context, private val memoria: Memoria? = null) : Hands {
    private val tracedCalls = java.util.concurrent.ThreadPoolExecutor(0, 2, 10,
        java.util.concurrent.TimeUnit.SECONDS, java.util.concurrent.SynchronousQueue())
    private val app = context.applicationContext
    private val pm = app.packageManager

    override fun remember(fact: String): Boolean = memoria?.remember(fact)?.let {
        it is com.zirakusa.gatewayhub.assistant.agent.MemoryRules.Change.Done || it == com.zirakusa.gatewayhub.assistant.agent.MemoryRules.Change.Same
    } ?: false

    private fun pkg(a: FamilyApp) = a.packages.firstOrNull { pm.getLaunchIntentForPackage(it) != null }
    override fun installed(app: FamilyApp) = pkg(app) != null

    /** Starts [intent] in [a] when it understands it; otherwise (when [fallback]) the same order for any app. */
    private fun start(intent: Intent, a: FamilyApp?, fallback: Boolean = true): Boolean {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val mine = a?.let(::pkg)?.let { Intent(intent).setPackage(it) }
        for (i in listOfNotNull(mine?.takeIf { it.resolveActivity(pm) != null }, intent.takeIf { fallback && it.resolveActivity(pm) != null })) {
            try { app.startActivity(i); return true } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
        }
        return false
    }

    override fun open(app: FamilyApp): Boolean {
        // A screen inside a package (Contactos in Teléfono) first; otherwise the first installed package's icon.
        val inside = app.activity?.let { a -> app.packages.map { Intent().setClassName(it, a) }.firstOrNull { it.resolveActivity(pm) != null } }
        val launch = inside ?: pkg(app)?.let(pm::getLaunchIntentForPackage) ?: return false
        return try { this.app.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: ActivityNotFoundException) { false }
    }

    /** Every icon of the home screen (visible through the launcher `<queries>` of the manifest), Arka's own left out. */
    private fun icon(name: String): InstalledApps.Entry? {
        val icons = runCatching { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0) }
            .getOrDefault(emptyList()).filter { it.activityInfo.packageName != app.packageName }
            .map { InstalledApps.Entry(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        return InstalledApps.best(name, icons)
    }

    /** Whether an icon of the home screen has that [name] (nothing is opened). */
    fun hasApp(name: String) = icon(name) != null

    override fun openInstalled(name: String): String? {
        val found = icon(name) ?: return null
        val launch = pm.getLaunchIntentForPackage(found.pkg) ?: return null
        return if (launchExternal(launch)) found.label else null
    }

    /**
     * Android lets no app force another one shut: what a family player plays is stopped first (a playing app stays alive
     * as a foreground service), then Android is asked to close the app's processes, which it does while the app is not on
     * screen (Lucía is in front when she hears the order).
     */
    override fun close(app: FamilyApp?, name: String?): String? {
        val (label, target) = app?.let { a -> pkg(a)?.let { a.name to it } } ?: name?.let(::icon)?.let { it.label to it.pkg } ?: return null
        if (target == this.app.packageName) return null
        if (app != null && app.id in setOf("stone", "video") && activePlayer() == app.id) button(KeyEvent.KEYCODE_MEDIA_STOP)
        runCatching { this.app.getSystemService(android.app.ActivityManager::class.java)?.killBackgroundProcesses(target) }
        return label
    }

    /**
     * Spotify and YouTube Music: Android's «play from search» (an empty query plays or resumes what the app chooses).
     * YouTube: its search with the query, or the app alone. Null when the app is not installed.
     */
    override fun playIn(player: OutsidePlayers.Player, query: String?): Boolean? {
        val launch = pm.getLaunchIntentForPackage(player.pkg) ?: return null
        if (player.plays) {
            val play = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(player.pkg)
                .putExtra(SearchManager.QUERY, query.orEmpty())
                .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            if (play.resolveActivity(pm) != null && launchExternal(play)) return true
        } else if (query != null) {
            val search = Intent(Intent.ACTION_SEARCH).setPackage(player.pkg).putExtra(SearchManager.QUERY, query)
            if (search.resolveActivity(pm) != null && launchExternal(search)) return true
        }
        return launchExternal(launch)
    }

    private val stone get() = Catalog.byId("stone")

    /** Android's «play from search»: an empty query means «anything», which Stone plays shuffled. */
    /** Called when music was asked for but nothing sounds a few seconds later (see [PlayCheck]). */
    var onSilent: () -> Unit = {}
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    /** What was asked last («alone»), so the second try can look for it with Stone's own tools. */
    private var asked: String? = null
    private val check = PlayCheck(playing = { audio?.isMusicActive == true }, press = { if (!playAsked()) button(KeyEvent.KEYCODE_MEDIA_PLAY) },
        later = { ms, run -> main.postDelayed(run, ms) }, silent = { onSilent() })

    /**
     * Stone was closed, so its tools could not answer: now that it is up, look for what was asked and play it (MCP on the
     * phone, only with «Permitir MCP local»). False when there is nothing to look for or Stone still can't answer.
     */
    private fun playAsked(): Boolean {
        val query = asked ?: return false
        val found = runCatching { tool(stone, "library_search", org.json.JSONObject().put("query", query).put("kind", "audio").put("limit", MusicPick.MAX)) }.getOrNull()
        val pick = MusicPick.pick(query, found?.optJSONArray("results")) ?: return false
        return runCatching { tool(stone, "player_play_songs", org.json.JSONObject().put("songIds", pick.ids.joinToString(","))) }.getOrNull() != null
    }

    override fun playMusic(query: String?): Boolean {
        asked = query
        val play = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(SearchManager.QUERY, query.orEmpty())
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, if (query == null) "vnd.android.cursor.item/*" else MediaStore.Audio.Media.ENTRY_CONTENT_TYPE)
        // An older Stone does not know the order: it is opened, and PlayCheck presses «play» once it is up.
        val ok = start(play, stone, fallback = false) || open(stone)
        if (ok) check.start()
        return ok
    }

    override fun playRecommended(): Boolean {
        asked = null
        if (!start(Intent(PLAY_RECOMMENDED), stone, fallback = false)) return playMusic(null)
        check.start(); return true
    }

    /** A media button, for whatever player has the music. */
    private fun button(code: Int): Boolean {
        val a = audio ?: return false
        a.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)); a.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        return true
    }

    override fun media(key: MediaKey): Boolean {
        val code = when (key) { MediaKey.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE; MediaKey.RESUME -> KeyEvent.KEYCODE_MEDIA_PLAY
            MediaKey.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT; MediaKey.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            // Players go back to the start of the song on «previous» once a few seconds have played.
            MediaKey.RESTART -> KeyEvent.KEYCODE_MEDIA_PREVIOUS }
        if (!button(code)) return false
        if (key == MediaKey.PAUSE) check.cancel() else check.start()
        return true
    }

    override fun alarm(hour: Int, minute: Int) = start(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, hour)
        .putExtra(AlarmClock.EXTRA_MINUTES, minute).putExtra(AlarmClock.EXTRA_SKIP_UI, true), Catalog.byId("reloj"))

    override fun timer(seconds: Int) = start(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds)
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true), Catalog.byId("reloj"))

    override fun dial(number: String) = start(Intent(Intent.ACTION_DIAL, "tel:${Uri.encode(number)}".toUri()), Catalog.byId("telefono"))

    override fun placeCall(number: String, speaker: Boolean): Boolean {
        if (!number.matches(Regex("[+0-9 ().-]+"))) return false
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED)
            throw Hands.NoCallPermission()
        val intent = Intent(Intent.ACTION_CALL, Uri.fromParts("tel", number, null))
            .putExtra(android.telecom.TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, speaker)
        return launchExternal(intent)
    }

    override fun searchWeb(query: String): Boolean {
        val url = Uri.Builder().scheme("https").authority("www.google.com").path("search")
            .appendQueryParameter("q", query).build()
        return launchExternal(Intent(Intent.ACTION_VIEW, url).addCategory(Intent.CATEGORY_BROWSABLE))
    }

    private fun launchExternal(intent: Intent): Boolean = try {
        app.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    override fun message(number: String, text: String?) = start(Intent(Intent.ACTION_SENDTO, "smsto:${Uri.encode(number)}".toUri())
        .apply { if (text != null) putExtra("sms_body", text) }, Catalog.byId("sms"))

    /**
     * The contact said: from the phone's contacts with the permission, otherwise through Teléfono (it already has it),
     * so Lucía needs no permission of her own. Close names are tried too («Vox» finds «Box»).
     */
    override fun person(name: String): Person? {
        val allowed = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        val found = if (allowed) contacts(name).ifEmpty { People.guesses(name).flatMap(::contacts).distinct() }
            else byPhoneApp(name) ?: throw Hands.NoContacts()
        return People.best(found, name)
    }

    private fun contacts(query: String): List<Person> {
        val uri = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(query))
        val found = ArrayList<Person>()
        runCatching {
            app.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                while (c.moveToNext() && found.size < 50) found += Person(c.getString(0).orEmpty(), c.getString(1).orEmpty())
            }
        }
        return found
    }

    /** Teléfono's contacts_search; null when Teléfono is missing, too old or can't read the contacts either. */
    private fun byPhoneApp(name: String): List<Person>? {
        fun search(q: String): List<Person>? = runCatching {
            tool(Catalog.byId("telefono"), "contacts_search", org.json.JSONObject().put("query", q.take(100)).put("limit", 50))
        }.getOrNull()?.optJSONArray("contacts")?.let { list ->
            (0 until list.length()).mapNotNull { list.optJSONObject(it) }.map { Person(it.optString("name"), it.optString("phone").takeIf { p -> p != "null" }.orEmpty()) }
        }
        val first = search(name) ?: return null
        return first.ifEmpty { People.guesses(name).flatMap { search(it).orEmpty() }.distinct() }
    }

    /** The «Hoy» summary each family app gives (only to apps signed by the same developer, like this one). */
    override fun summary(app: FamilyApp): Summary? {
        val p = pkg(app) ?: return null
        return runCatching {
            val b = this.app.contentResolver.call("content://$p.summary".toUri(), "summary", null, null) ?: return null
            Summary(b.getString("title").orEmpty(), b.getStringArrayList("lines").orEmpty(), b.getString("empty").orEmpty())
        }.getOrNull()
    }

    /** Notas' inbox: only adds a note, and only for apps signed by the same developer (the ACT permission). */
    override fun saveNote(title: String, body: String, folder: String): Long? {
        val p = pkg(Catalog.byId("notas")) ?: return null
        val extras = Bundle().apply { putString("title", title); putString("body", body); putString("folder", folder) }
        return runCatching { app.contentResolver.call("content://$p.inbox".toUri(), "add_note", null, extras)?.getLong("id") }
            .getOrNull()?.takeIf { it > 0 }
    }

    /**
     * Back to Lucía once the other app has started (music keeps playing behind). Android lets the Hub come to the front
     * while it may draw over other apps or is the phone's assistant; otherwise the other app simply stays.
     */
    override fun comeBack() {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            runCatching {
                pm.getLaunchIntentForPackage(app.packageName)?.let { app.startActivity(it
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            }
        }, 1_800)
    }

    override fun inCall(): Boolean =
        audio?.mode in setOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)

    private fun phoneAllowed() = ContextCompat.checkSelfPermission(app, Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED
    private val telecom get() = app.getSystemService(android.telecom.TelecomManager::class.java)

    @Suppress("DEPRECATION") // the way for an assistant (not the phone app) to answer; still supported
    override fun answerCall(): Boolean {
        if (!phoneAllowed()) throw Hands.NoPhone()
        val t = telecom ?: return false
        // Nothing happens when no call is ringing (knowing it would need another permission).
        return try { t.acceptRingingCall(); true } catch (_: SecurityException) { throw Hands.NoPhone() }
    }

    @Suppress("DEPRECATION")
    override fun endCall(): Boolean {
        if (!phoneAllowed()) throw Hands.NoPhone()
        val t = telecom ?: return false
        return try { if (android.os.Build.VERSION.SDK_INT >= 28) t.endCall() else false } catch (_: SecurityException) { throw Hands.NoPhone() }
    }

    /**
     * One MCP tool of a family app, on the phone: the app's link channel (signature-protected) runs it with the hub's own
     * token, through the same handler as the relay, so all its rules hold. No internet.
     */
    override fun tool(app: FamilyApp, name: String, args: org.json.JSONObject) = callTool(app, name, args, null)

    override fun tracedTool(app: FamilyApp, name: String, args: org.json.JSONObject, id: String) =
        tracedCall { callTool(app, name, args, id) }

    override fun mcpPing(app: FamilyApp, id: String) =
        tracedCall { callTool(app, "", org.json.JSONObject(), id, method = "ping") } != null

    private fun tracedCall(exchange: () -> org.json.JSONObject?): org.json.JSONObject? {
        val task = try {
            tracedCalls.submit<org.json.JSONObject?> { exchange() }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            throw Hands.ToolError("PROVIDER_BUSY", t("Stone aún está atendiendo otra petición. Revisa su reproductor.", "Stone is still handling another request. Check its player."))
        }
        return try {
            task.get(5, java.util.concurrent.TimeUnit.SECONDS)
        } catch (_: java.util.concurrent.TimeoutException) {
            // IPC may keep running on Stone. Never retry a write merely because its reply took too long.
            task.cancel(true)
            null
        } catch (failure: java.util.concurrent.ExecutionException) {
            throw (failure.cause as? Exception ?: failure)
        }
    }

    /** What an app gives as its reason: its words, shown but never more than a few lines. */
    private fun said(message: String?) = com.zirakusa.gatewayhub.assistant.local.ChannelState.text(message, 300)

    private fun callTool(app: FamilyApp, name: String, args: org.json.JSONObject, id: String?, method: String = "tools/call"): org.json.JSONObject? {
        val p = pkg(app) ?: return null
        if (!Prefs(this.app).localMcp) throw Hands.ToolOff()
        if (id != null && pm.resolveContentProvider("$p.hublink", 0) == null)
            throw Hands.ToolError("PROVIDER_UNAVAILABLE", "")
        val request = org.json.JSONObject().put("jsonrpc", "2.0").put("id", id ?: 1).put("method", method).apply {
                if (method == "tools/call") put("params", org.json.JSONObject().put("name", name).put("arguments", args))
            }.toString()
        val answer = try { com.zirakusa.gatewayhub.assistant.local.IpcClient.tool(this.app, "$p.hublink", request, com.zirakusa.gatewayhub.assistant.local.IpcOrigin.VOICE) }
            catch (_: SecurityException) { throw Hands.ToolError("NO_PERMISSION", t("Reinstala Arka después de la app.", "Reinstall Arka after the app.")) }
            catch (_: IllegalArgumentException) { return null } ?: return null
        when (answer.getString("error")) {
            null -> Unit
            else -> throw Hands.ToolError(answer.getString("error").orEmpty(), said(answer.getString("message")))
        }
        val envelope = org.json.JSONObject(answer.getString("response") ?: return null)
        if (id != null && envelope.opt("id") != id) return null
        if (id != null && envelope.optJSONObject("error")?.optInt("code") == -32602) {
            throw Hands.ToolError("TOOL_UNAVAILABLE", "")
        }
        val result = envelope.optJSONObject("result") ?: return null
        val content = result.optJSONObject("structuredContent") ?: org.json.JSONObject()
        if (result.optBoolean("isError")) content.optJSONObject("error").let { e ->
            throw Hands.ToolError(e?.optString("code").orEmpty(), said(e?.optString("message")))
        }
        return content
    }

    override fun capture(selfie: Boolean) = start(Intent(CAPTURE).putExtra("selfie", selfie), Catalog.byId("camara"), fallback = false)

    /** The torch of the back camera; no permission needed. */
    override fun torch(on: Boolean): Boolean = runCatching {
        val cam = app.getSystemService(android.hardware.camera2.CameraManager::class.java) ?: return false
        val id = cam.cameraIdList.firstOrNull { cam.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return false
        cam.setTorchMode(id, on); true
    }.getOrDefault(false)

    /** The phone's brightest raw value: 255 on most phones, more on some (Xiaomi); Android's own setting when it says. */
    private val maxBrightness: Int by lazy {
        @android.annotation.SuppressLint("DiscouragedApi")
        val id = android.content.res.Resources.getSystem().getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
        runCatching { android.content.res.Resources.getSystem().getInteger(id) }.getOrNull()?.takeIf { it in 1..65535 } ?: 255
    }

    override fun brightness(): Int = runCatching {
        val raw = android.provider.Settings.System.getInt(app.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS)
        Brightness.percent(raw, maxOf(maxBrightness, raw))
    }.getOrDefault(50)

    /** Manual brightness (automatic would undo it at once); needs «Modificar ajustes del sistema» for Arka. */
    override fun setBrightness(percent: Int): Boolean {
        if (!android.provider.Settings.System.canWrite(app)) throw Hands.NeedWriteSettings()
        return runCatching {
            val r = app.contentResolver
            android.provider.Settings.System.putInt(r, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE, android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            android.provider.Settings.System.putInt(r, android.provider.Settings.System.SCREEN_BRIGHTNESS, Brightness.raw(percent, maxBrightness))
        }.getOrDefault(false)
    }

    private val audio get() = app.getSystemService(AudioManager::class.java)

    /**
     * Which family player sounds now: only when the phone is playing media at all, then Stone and Stone Video are each
     * asked their state (through Arka's local MCP; nothing when it is off).
     */
    override fun activePlayer(): String? {
        if (audio?.isMusicActive != true) return null
        for (id in listOf("stone", "video")) {
            val player = Catalog.byId(id)
            if (!installed(player)) continue
            val state = runCatching { tool(player, "player_state", org.json.JSONObject()) }.getOrNull() ?: continue
            if (state.optBoolean("playing")) return id
        }
        return null
    }
    override fun volume(): Int = audio?.let { a -> 100 * a.getStreamVolume(AudioManager.STREAM_MUSIC) / maxOf(1, a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)) } ?: 0
    /** The media volume, shown on screen like the phone's buttons do; false when the phone doesn't allow it (Do not disturb). */
    override fun setVolume(percent: Int): Boolean = runCatching {
        val a = audio ?: return false
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        a.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * percent.coerceIn(0, 100) / 100f), AudioManager.FLAG_SHOW_UI)
        true
    }.getOrDefault(false)

    /** Opens a note in Notas (after a count was saved there). */
    fun openNote(id: Long): Boolean {
        val p = pkg(Catalog.byId("notas")) ?: return false
        val i = (pm.getLaunchIntentForPackage(p) ?: return false).putExtra("note_id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { app.startActivity(i); true } catch (_: ActivityNotFoundException) { false }
    }

    companion object {
        const val PLAY_RECOMMENDED = "com.zirakusa.family.action.PLAY_RECOMMENDED"
        const val CAPTURE = "com.zirakusa.family.action.CAPTURE"
    }
}
