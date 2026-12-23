package com.zirakusa.gatewayhub.family

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.content.pm.Signature
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import com.zirakusa.gatewayhub.assistant.local.IpcClient
import com.zirakusa.gatewayhub.data.PackageScanner
import org.json.JSONObject
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowContentResolver

/** An installed family app whose provider answers with [reply]; it remembers every call Arka made ([calls]). */
class FamilyApp(private val context: Context, val packageName: String, label: String, sameSignature: Boolean = true,
    var reply: (method: String, extras: Bundle?) -> Bundle?) {
    val authority = "$packageName.hublink"
    val calls = mutableListOf<Pair<String, Bundle?>>()
    fun count(method: String) = calls.count { it.first == method }
    /** What ran without a signature: must always be none. */
    val unsignedTools get() = calls.count { it.first == "tool" && it.second?.containsKey("mac") != true }

    init {
        val pm = shadowOf(context.packageManager)
        val app = ApplicationInfo().apply { packageName = this@FamilyApp.packageName; name = label; nonLocalizedLabel = label; flags = ApplicationInfo.FLAG_INSTALLED }
        val info = ProviderInfo().apply { packageName = app.packageName; name = "Hub"; authority = this@FamilyApp.authority; applicationInfo = app; exported = true }
        @Suppress("DEPRECATION")
        pm.getInternalMutablePackageInfo(context.packageName).signatures = arrayOf(FAMILY)
        @Suppress("DEPRECATION")
        pm.installPackage(PackageInfo().apply { packageName = app.packageName; applicationInfo = app; versionName = "1.0"; signatures = arrayOf(if (sameSignature) FAMILY else OTHER); providers = arrayOf(info) })
        val main = ComponentName(packageName, "$packageName.MainActivity")
        pm.addOrUpdateActivity(ActivityInfo().apply { packageName = main.packageName; name = main.className; applicationInfo = app; exported = true
            metaData = Bundle().apply { putString(PackageScanner.META_LINK, authority) } })
        pm.addIntentFilterForActivity(main, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        pm.addIntentFilterForActivity(main, IntentFilter(PackageScanner.ACTION).apply { addCategory(Intent.CATEGORY_DEFAULT) })
        IpcClient.forget(authority)
        ShadowContentResolver.registerProviderInternal(authority, object : ContentProvider() {
            override fun onCreate() = true
            override fun call(method: String, arg: String?, extras: Bundle?): Bundle? { calls += method to extras; return reply(method, extras) }
            override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
            override fun getType(u: Uri): String? = null
            override fun insert(u: Uri, v: ContentValues?): Uri? = null
            override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
            override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
        })
    }

    companion object {
        private val FAMILY = Signature("0a"); private val OTHER = Signature("0b")
        const val ARKA = "com.zirakusa.gatewayhub"
        /** A JSON-RPC answer with [content]; an app's refusal when [error] is given. */
        fun answer(content: JSONObject, error: String? = null, message: String = "") = JSONObject().put("jsonrpc", "2.0").put("id", 1)
            .put("result", JSONObject().put("isError", error != null).put("structuredContent",
                if (error == null) content else JSONObject().put("error", JSONObject().put("code", error).put("message", message)))).toString()
    }
}
