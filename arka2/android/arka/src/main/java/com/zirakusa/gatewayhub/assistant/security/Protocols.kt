package com.zirakusa.gatewayhub.assistant.security

import com.zirakusa.gatewayhub.Idioma.t

/**
 * Which protocol an open port speaks, from what the server says first after the connection opens (its banner). Arka never
 * sends anything: protocols that wait for the client (http, TLS…) stay unknown, and the port's usual name is shown. Pure.
 */
object Protocols {
    /** The most a scan reads from one port. */
    const val MAX_BANNER = 64

    /** Protocols that, open to the network, let someone log in or take over the phone. */
    val DANGEROUS = setOf("SSH", "Telnet", "FTP", "VNC", "ADB")

    fun identify(banner: ByteArray): String? {
        if (banner.isEmpty()) return null
        val text = String(banner, Charsets.ISO_8859_1)
        return when {
            text.startsWith("SSH-") -> "SSH"
            text.startsWith("RFB ") -> "VNC"
            banner[0] == 0xFF.toByte() && banner.size >= 2 && (banner[1].toInt() and 0xFF) in 0xFB..0xFE -> "Telnet"
            text.startsWith("CNXN") -> "ADB"
            text.startsWith("220") && text.contains("FTP", ignoreCase = true) -> "FTP"
            text.startsWith("220") && text.contains("SMTP", ignoreCase = true) -> "SMTP"
            text.startsWith("220") -> "FTP / SMTP"
            text.startsWith("+OK") -> "POP3"
            text.startsWith("* OK") -> "IMAP"
            text.startsWith("HTTP/") -> "HTTP"
            text.startsWith("AMQP") -> "AMQP"
            banner.size > 5 && banner[4] == 0x0A.toByte() && banner[3] == 0.toByte() -> "MySQL"
            else -> null
        }
    }

    /** The protocol a well-known port usually speaks, when the server said nothing. */
    fun usual(port: Int): String? = when (port) {
        22, 8022 -> "SSH"; 21 -> "FTP"; 23 -> "Telnet"; 53 -> "DNS"; 80, 3000, 5000, 8000, 8080, 8081, 8888, 9000 -> "HTTP"
        443 -> "HTTPS (TLS)"; 139, 445 -> "SMB"; 1080 -> "SOCKS"; 1883 -> "MQTT"; 1900 -> "UPnP (SSDP)"; 5900 -> "VNC"
        3389 -> "RDP"; 5555, 5037 -> "ADB"; 7000 -> "AirPlay"; 8765, 8766 -> "HTTP · JSON-RPC (MCP)"; 11434, 1234 -> t("HTTP (API de IA)", "HTTP (AI API)")
        else -> null
    }
}
