package com.zirakusa.gatewayhub.assistant.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import com.zirakusa.gatewayhub.assistant.local.ChannelState
import com.zirakusa.gatewayhub.data.LocalApp

/**
 * Reads, from Android, what [AppAudit] needs about each family app Arka can see (the ones that declare the family's entry,
 * FAMILIA.md §2; no QUERY_ALL_PACKAGES) and about Arka itself. Only the package's manifest and its granted permissions:
 * nothing inside the apps is opened.
 */
internal class AppInspector(private val context: Context) {
    private val pm = context.packageManager

    /** [apps]: the family apps found by the scanner; [channels]: each package's IPC channel, as it says. */
    fun facts(apps: List<LocalApp>, channels: Map<String, ChannelState>): List<AppFacts> {
        val own = LocalApp(context.packageName, context.applicationInfo.loadLabel(pm).toString(), "", null, true)
        return (apps.filter { it.packageName != own.packageName } + own).mapNotNull { app ->
            runCatching { facts(app, channels[app.packageName]) }.getOrNull()
        }
    }

    @Suppress("DEPRECATION")
    private fun facts(app: LocalApp, channel: ChannelState?): AppFacts {
        val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS
        val info = pm.getPackageInfo(app.packageName, flags)
        val a = info.applicationInfo ?: error("no application")
        val granted = granted(info)
        return AppFacts(
            label = app.label, packageName = app.packageName, sameDeveloper = app.sameDeveloper,
            internet = "android.permission.INTERNET" in granted,
            cleartext = a.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC != 0,
            debuggable = a.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            allowBackup = a.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0,
            sensitive = Sensitive.of(granted),
            openComponents = open(info),
            hubLink = app.linkAuthority != null,
            summary = info.providers.orEmpty().any { it.authority == "${app.packageName}.summary" },
            ipc = channel?.on, channel = channel,
            ports = AppAudit.portsOf(app.packageName),
        )
    }

    private fun granted(info: PackageInfo): Set<String> {
        val names = info.requestedPermissions.orEmpty()
        val states = info.requestedPermissionsFlags ?: IntArray(0)
        return names.indices.filter { states.getOrElse(it) { 0 } and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }.map { names[it] }.toSet()
    }

    /** Exported and asking no permission; the launcher's entry (where the family's discovery entry lives too) is expected. */
    private fun open(info: PackageInfo): List<OpenComponent> {
        val entry = pm.getLaunchIntentForPackage(info.packageName)?.component?.className
        fun short(name: String) = name.removePrefix(info.packageName)
        return buildList {
            info.activities.orEmpty().filter { it.exported && it.permission == null && it.name != entry && it.targetActivity != entry }
                .forEach { add(OpenComponent(OpenComponent.Kind.ACTIVITY, short(it.name))) }
            info.services.orEmpty().filter { it.exported && it.permission == null }.forEach { add(OpenComponent(OpenComponent.Kind.SERVICE, short(it.name))) }
            info.receivers.orEmpty().filter { it.exported && it.permission == null }.forEach { add(OpenComponent(OpenComponent.Kind.RECEIVER, short(it.name))) }
            info.providers.orEmpty().filter { it.exported && it.readPermission == null && it.writePermission == null }
                .forEach { add(OpenComponent(OpenComponent.Kind.PROVIDER, short(it.name))) }
        }
    }
}
