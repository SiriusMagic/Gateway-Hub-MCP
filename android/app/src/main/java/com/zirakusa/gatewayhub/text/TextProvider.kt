package com.zirakusa.gatewayhub.text

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.content.edit
import com.zirakusa.gatewayhub.data.CredentialWipe
import kotlinx.coroutines.runBlocking

/**
 * `content://<Arka>.text`: the family's way to ask Arka for text (Notas' «Generar / Regenerar»). Android checks no
 * permission on `call`, so each call checks it: the ACT permission and exactly Arka's signature. Methods:
 * `transform_text` (arg: the request JSON → `response`: the answer JSON) and `cancel` (arg: the request_id).
 * Called on a binder thread: it may wait, the asking app never waits on its main thread.
 */
class TextProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val context = context ?: return Bundle()
        // Android may call a provider before Application.onCreate: the old credentials go first here too.
        CredentialWipe.ensure(context)
        val caller = callingPackage
        val signed = caller != null && context.checkCallingPermission(ACT) == PackageManager.PERMISSION_GRANTED &&
            context.packageManager.checkSignatures(context.packageName, caller) == PackageManager.SIGNATURE_MATCH
        val service = TextAi.service(context)
        return when (method) {
            METHOD_TRANSFORM -> Bundle().apply {
                putString(RESPONSE, runBlocking { service.transform(arg, caller, signed) }.toJson())
            }
            METHOD_CANCEL -> Bundle().apply { putBoolean(CANCELLED, signed && service.cancel(caller, arg)) }
            else -> Bundle()
        }
    }

    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    companion object {
        const val ACT = "com.zirakusa.family.permission.ACT"
        const val METHOD_TRANSFORM = "transform_text"
        const val METHOD_CANCEL = "cancel"
        const val RESPONSE = "response"
        const val CANCELLED = "cancelled"
    }
}

/** The one text service of Arka's process, with its real engines and its log in private preferences. */
object TextAi {
    @Volatile private var instance: TextService? = null

    fun service(context: Context): TextService = instance ?: synchronized(this) {
        instance ?: create(context.applicationContext).also { instance = it }
    }

    /** Only for tests: a service with other engines. */
    internal fun use(service: TextService?) { instance = service }

    fun log(context: Context): TextLog {
        val prefs = Prefs(context.applicationContext)
        return TextLog(prefs::load, prefs::save) { Log.i("ArkaText", it) }
    }

    private fun create(app: Context) = TextService(listOf(RulesEngine, LocalModelEngine(app), ApiEngine(app)), log(app))

    private class Prefs(context: Context) {
        private val p = context.getSharedPreferences("text_log", Context.MODE_PRIVATE)
        fun load(): String? = p.getString("entries", null)
        fun save(json: String) = p.edit { putString("entries", json) }
    }
}
