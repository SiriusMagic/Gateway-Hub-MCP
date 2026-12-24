package com.zirakusa.gatewayhub.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/** An app on this phone that declares support for Arka (only what it declares; nothing is started). */
data class LocalApp(val packageName: String, val label: String, val version: String, val prefix: String?, val sameDeveloper: Boolean,
    /** content:// authority of the app's signed IPC channel (FAMILIA.md §3); null when none. */
    val linkAuthority: String? = null)

/**
 * Finds compatible apps with one targeted query (the ACTION intent declared in <queries>), without
 * the "see all apps" permission. An app is "same developer" only when Android confirms it is signed
 * with the same key as this app: a look-alike cannot pass for Stone.
 */
class PackageScanner(private val context: Context) {
    fun installed(): List<LocalApp> {
        val pm = context.packageManager
        val found = pm.queryIntentActivities(Intent(ACTION).addCategory(Intent.CATEGORY_DEFAULT), PackageManager.GET_META_DATA)
        return found.mapNotNull { it.activityInfo }.distinctBy { it.packageName }.map { info ->
            val pkg = info.packageName
            val prefix = info.metaData?.getString(META_PREFIX)?.takeIf { p -> Regex("^[a-z][a-z0-9]{0,15}_$").matches(p) }
            val version = runCatching { pm.getPackageInfo(pkg, 0).versionName }.getOrNull().orEmpty()
            // The authority must belong to that same package: an app cannot point the hub at another app's provider.
            val authority = info.metaData?.getString(META_LINK)?.takeIf { it.startsWith("$pkg.") && Regex("^[A-Za-z0-9._]+$").matches(it) }
            LocalApp(pkg, info.applicationInfo.loadLabel(pm).toString().take(60), version, prefix,
                pm.checkSignatures(context.packageName, pkg) == PackageManager.SIGNATURE_MATCH, authority)
        }
    }

    companion object {
        /** Declared by compatible apps (Stone: MainActivity) together with [META_PREFIX]. */
        const val ACTION = "com.zirakusa.gatewayhub.action.APP"
        const val META_PREFIX = "com.zirakusa.gatewayhub.module"
        const val META_LINK = "com.zirakusa.gatewayhub.link"
    }
}

