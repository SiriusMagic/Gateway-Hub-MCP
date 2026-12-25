package com.zirakusa.gatewayhub.assistant.security

import com.zirakusa.gatewayhub.Idioma.t

/**
 * «Apps y protocolos»: for each app of the family on the phone (and Arka itself), by which ways it can be reached and how
 * well it keeps them shut. Pure; [AppInspector] reads the facts from Android and the port scan adds the ports.
 */

/** A way into an app, with the protocol it speaks. */
enum class Channel(val protocol: String) {
    /** A TCP port on 127.0.0.1 (only old versions: Stone before 1.8.0 used 8765, Stone Video before 0.8.0 used 8766). */
    LOCAL_PORT("http · tcp"),
    /** `content://<id>.hublink`: Arka and Lucía, with the family's signature (FAMILIA.md §3). */
    HUB_LINK("content:// · firma"),
    /** `content://<id>.summary`: Inicio's «Hoy» card (FAMILIA.md §7), with the family's signature. */
    SUMMARY("content:// · firma"),
    /** Any other component other apps may start or bind (exported) without a permission. */
    OPEN_COMPONENT("intent"),
}

/** Permissions worth knowing an app holds, granted right now. */
/** [label]: as the screen and Lucía say it. */
enum class Sensitive(private val es: String, private val en: String, val permissions: Set<String>) {
    CAMERA("cámara", "camera", setOf("android.permission.CAMERA")),
    MICROPHONE("micrófono", "microphone", setOf("android.permission.RECORD_AUDIO")),
    LOCATION("ubicación", "location", setOf("android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION")),
    CONTACTS("contactos", "contacts", setOf("android.permission.READ_CONTACTS", "android.permission.WRITE_CONTACTS")),
    CALLS("llamadas", "calls", setOf("android.permission.READ_CALL_LOG", "android.permission.CALL_PHONE", "android.permission.ANSWER_PHONE_CALLS")),
    SMS("SMS", "SMS", setOf("android.permission.READ_SMS", "android.permission.SEND_SMS", "android.permission.RECEIVE_SMS")),
    FILES("archivos", "files", setOf("android.permission.READ_EXTERNAL_STORAGE", "android.permission.READ_MEDIA_IMAGES", "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_AUDIO", "android.permission.MANAGE_EXTERNAL_STORAGE")),
    ;

    val label get() = t(es, en)

    companion object {
        fun of(granted: Collection<String>): Set<Sensitive> = entries.filter { s -> s.permissions.any { it in granted } }.toSet()
    }
}

/** An exported component that asks no permission: any app may start it, bind it or (a provider) read it. */
data class OpenComponent(val kind: Kind, val name: String) {
    enum class Kind { ACTIVITY, SERVICE, RECEIVER, PROVIDER }
    override fun toString() = "${kind.name.lowercase()} $name"
}

/**
 * What Android says about one app. [openComponents]: exported components that ask no permission (the launcher's own
 * entry, where the family's discovery entry also lives, is expected and left out by [AppInspector]).
 * [ipc]: its «Conexión IPC con Gateway Hub» is on (null when the app does not say); [channel]: all it says of it. [ports]: the TCP ports it is known to open.
 */
data class AppFacts(
    val label: String, val packageName: String, val sameDeveloper: Boolean, val internet: Boolean, val cleartext: Boolean,
    val debuggable: Boolean, val allowBackup: Boolean, val sensitive: Set<Sensitive>, val openComponents: List<OpenComponent>,
    val hubLink: Boolean, val summary: Boolean, val ipc: Boolean?, val ports: List<Int> = emptyList(),
    val channel: com.zirakusa.gatewayhub.assistant.local.ChannelState? = null,
)

/** Something to look at in one app, and how much it matters. [detail]: a port, a component, a permission… */
data class AppIssue(val code: String, val risk: Risk, val detail: String = "")

data class AppReport(val facts: AppFacts, val channels: List<Pair<Channel, String>>, val issues: List<AppIssue>) {
    val risk: Risk get() = issues.maxOfOrNull { it.risk } ?: Risk.OK
}

object AppAudit {
    /** The ports each family app is known to open: none since Stone 1.8.0 and Stone Video 0.8.0 (FAMILIA.md §3, IPC only). */
    val PORTS = emptyMap<String, Int>()

    fun portsOf(packageName: String) = listOfNotNull(PORTS[packageName])

    /**
     * One app's ways in and what to look at. [scan]: the last port scan (null: not yet), so a family port open to the
     * Wi‑Fi shows up on the app that owns it.
     */
    fun report(f: AppFacts, scan: List<PortFinding>?): AppReport {
        val channels = buildList {
            f.ports.forEach { add(Channel.LOCAL_PORT to "127.0.0.1:$it") }
            if (f.hubLink) add(Channel.HUB_LINK to "${f.packageName}.hublink")
            if (f.summary) add(Channel.SUMMARY to "${f.packageName}.summary")
            f.openComponents.forEach { add(Channel.OPEN_COMPONENT to it.toString()) }
        }
        val issues = buildList {
            if (!f.sameDeveloper) add(AppIssue("OTHER_SIGNATURE", Risk.HIGH))
            f.ports.forEach { p ->
                val found = scan?.firstOrNull { it.port == p }
                if (found?.exposure == Exposure.NETWORK) add(AppIssue("PORT_ON_NETWORK", Risk.HIGH, "$p"))
            }
            if (f.cleartext) add(AppIssue("CLEARTEXT", Risk.WATCH))
            if (f.debuggable) add(AppIssue("DEBUGGABLE", Risk.WATCH))
            if (f.allowBackup) add(AppIssue("BACKUP", Risk.WATCH))
            // A provider anyone can read is data out of the app; an open screen or service is usual (sharing, media).
            f.openComponents.forEach { add(AppIssue(if (it.kind == OpenComponent.Kind.PROVIDER) "OPEN_PROVIDER" else "OPEN_COMPONENT",
                if (it.kind == OpenComponent.Kind.PROVIDER) Risk.WATCH else Risk.OK, it.name)) }
        }
        return AppReport(f, channels, issues.sortedByDescending { it.risk.ordinal })
    }

    /** Every app's report, the riskiest first. */
    fun reports(apps: List<AppFacts>, scan: List<PortFinding>?): List<AppReport> =
        apps.map { report(it, scan) }.sortedWith(compareBy({ -it.risk.ordinal }, { it.facts.label.lowercase() }))
}

/** The whole picture in a few numbers, for Lucía's answer: ports open, open to the Wi‑Fi, risky ones, apps to look at. */
data class SecurityCheck(val ports: Int, val network: Int, val highPorts: Int, val apps: Int, val appsToWatch: Int, val alarm: Boolean, val portsToWatch: Int = 0) {
    /** All that is marked «Revisar» or «Peligro» below: ports, apps, and who keeps trying to get in. */
    val toReview get() = portsToWatch + appsToWatch + if (alarm) 1 else 0
    val ok get() = toReview == 0

    companion object {
        fun of(ports: List<PortFinding>, apps: List<AppReport>, access: AccessStats?) = SecurityCheck(
            ports.size, ports.count { it.exposure == Exposure.NETWORK }, ports.count { it.risk == Risk.HIGH },
            apps.size, apps.count { it.risk != Risk.OK }, access?.alarm == true, ports.count { it.risk != Risk.OK })
    }
}
