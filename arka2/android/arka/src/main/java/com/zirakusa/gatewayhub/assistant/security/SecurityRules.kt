package com.zirakusa.gatewayhub.assistant.security

import org.json.JSONObject

/**
 * «Puertos y accesos»: which ports this phone has open, who they are for and who can reach them, and who tried to get
 * into the family's Modo MCP. Pure rules; [PortScanner] knocks on the ports and Arka asks each app for its log.
 */

/** Who can reach an open port: only apps on this phone (127.0.0.1), or anything on the same network (Wi‑Fi). */
enum class Exposure { PHONE_ONLY, NETWORK }

enum class Risk { OK, WATCH, HIGH }

/** What a well-known port usually is. [family]: one of ours, which must stay inside the phone. */
data class KnownPort(val port: Int, val name: String, val family: Boolean = false)

/** [heard]: the protocol the port announced itself with ([Protocols.identify]), null when it said nothing. */
data class PortFinding(val port: Int, val exposure: Exposure, val known: KnownPort?, val heard: String? = null) {
    /** What it speaks: what it said, else what that port usually is. */
    val protocol: String? get() = heard ?: Protocols.usual(port)
    val risk: Risk get() = when {
        // Solo se mira 127.0.0.1: uno de estos podría responder también en la red, así que nunca se da por bueno.
        exposure == Exposure.PHONE_ONLY -> if (known == null || known.port in Ports.DANGEROUS || heard in Protocols.DANGEROUS) Risk.WATCH else Risk.OK
        known?.family == true -> Risk.HIGH             // ours must never be open to the network
        known?.port in Ports.DANGEROUS -> Risk.HIGH
        heard in Protocols.DANGEROUS -> Risk.HIGH      // a remote shell on an unusual port is still a remote shell
        else -> Risk.WATCH
    }
}

object Ports {
    val KNOWN = listOf(
        KnownPort(8765, "Stone antiguo (antes de 1.8.0) · Modo MCP", family = true), KnownPort(8766, "Stone Video antiguo (antes de 0.8.0) · Modo MCP", family = true),
        KnownPort(5555, "ADB por Wi‑Fi (depuración)"), KnownPort(5037, "Servidor ADB"), KnownPort(22, "SSH"), KnownPort(8022, "SSH (Termux)"),
        KnownPort(21, "FTP"), KnownPort(23, "Telnet"), KnownPort(80, "Web (http)"), KnownPort(443, "Web (https)"),
        KnownPort(139, "Compartir archivos (NetBIOS)"), KnownPort(445, "Compartir archivos (SMB)"), KnownPort(53, "DNS"),
        KnownPort(1080, "Proxy SOCKS"), KnownPort(1883, "MQTT"), KnownPort(3000, "Servidor de desarrollo"),
        KnownPort(5000, "Servidor web"), KnownPort(8000, "Servidor web"), KnownPort(8080, "Servidor web / llama.cpp"),
        KnownPort(8081, "Servidor web"), KnownPort(8888, "Servidor web"), KnownPort(9000, "Servidor web"),
        KnownPort(11434, "Ollama"), KnownPort(1234, "LM Studio"), KnownPort(5900, "Escritorio remoto (VNC)"),
        KnownPort(3389, "Escritorio remoto (RDP)"), KnownPort(1900, "UPnP"), KnownPort(7000, "AirPlay"),
    )
    /** Open to the network, these let someone in (debugging, remote shells, unencrypted logins, shared files). */
    val DANGEROUS = setOf(5555, 5037, 22, 8022, 21, 23, 139, 445, 5900, 3389)
    val QUICK = KNOWN.map { it.port }.sorted()
    val FULL = 1..65535

    fun known(port: Int) = KNOWN.firstOrNull { it.port == port }

    /** Ports open on 127.0.0.1 and which of them also answer on the phone's network address. */
    fun findings(phone: Collection<Int>, network: Collection<Int>, heard: Map<Int, String> = emptyMap()): List<PortFinding> =
        (phone + network).toSortedSet().map { p -> PortFinding(p, if (p in network) Exposure.NETWORK else Exposure.PHONE_ONLY, known(p), heard[p]) }
            .sortedWith(compareBy({ -it.risk.ordinal }, { it.port }))
}

/**
 * One request to an app's signed IPC channel, as the app wrote it down (`access_log`): when, who called (a package on
 * this phone), the answer and what was asked («tools/call rec_list»). Never the arguments or the answer. Apps no longer
 * have a link on the internet, so every entry comes from this phone.
 */
data class AccessEntry(val app: String, val at: Long, val from: String, val status: Int, val what: String) {
    /** Arka itself (only it passes the package and signature check; another package cannot take its name). */
    val byArka get() = from in ARKA
    /**
     * Arka asked while that app's switch was off: the app said no, and that is the switch working, not someone
     * knocking. Arka 0.10.0 and older listed every app's tools, so these filled the log at each Lucía start.
     */
    val switchOff get() = byArka && status == 403
    /** Turned away: wrong signature, channel off, bad session, too many, too big; never Arka meeting a switch off. */
    val refused get() = !switchOff && (status == 401 || status == 403 || status == 429 || status == 413)
    val reason get() = when {
        switchOff -> "IPC_OFF"; status == 401 -> "WRONG_TOKEN"; status == 403 -> "HUB_ONLY"; status == 429 -> "TOO_MANY"; status == 413 -> "TOO_BIG"
        status in 200..299 -> "OK"; else -> "ERROR"
    }

    companion object { val ARKA = setOf("com.zirakusa.gatewayhub", "com.zirakusa.gatewayhub.prueba") }
}

object AccessLogs {
    const val MAX = 200

    /** One app's log (its `access_log` answer); bad lines are skipped, and nothing it says is trusted past its shape. */
    fun parse(app: String, text: String?): List<AccessEntry> = runCatching {
        val a = JSONObject(text ?: return emptyList()).getJSONArray("log")
        (0 until minOf(a.length(), MAX)).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val at = o.optLong("at").takeIf { it > 0 } ?: return@mapNotNull null
            AccessEntry(app, at, clean(o.optString("from")), o.optInt("status"), o.optString("what").take(80))
        }
    }.getOrDefault(emptyList())

    /** Only a package name, an address literal or «local» is shown as the origin. */
    fun clean(from: String) = from.trim().takeIf { it.length in 2..100 && it.all { c -> c.isLetterOrDigit() || c == '.' || c == ':' || c == '_' } } ?: "?"
}

/** The picture of who tried to get in: refusals in the last day, and the origins that keep failing. */
data class AccessStats(val total: Int, val refused: Int, val refusedToday: Int, val suspects: List<Pair<String, Int>>, val lastRefused: AccessEntry?) {
    val alarm get() = suspects.isNotEmpty() || refusedToday >= ALARM_TODAY

    companion object {
        const val SUSPECT = 3
        const val ALARM_TODAY = 5

        fun of(entries: List<AccessEntry>, now: Long): AccessStats {
            val refused = entries.filter { it.refused }
            val suspects = refused.groupingBy { it.from }.eachCount()
                .filter { it.value >= SUSPECT }.toList().sortedByDescending { it.second }
            return AccessStats(entries.size, refused.size, refused.count { now - it.at <= 24 * 3_600_000L }, suspects, refused.maxByOrNull { it.at })
        }
    }
}
