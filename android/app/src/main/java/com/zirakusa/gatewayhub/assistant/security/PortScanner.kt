package com.zirakusa.gatewayhub.assistant.security

import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Knocks on this phone's own ports (only its own: 127.0.0.1 and its own Wi‑Fi address, never another device). A port
 * open on 127.0.0.1 is reachable by apps on the phone; one that also answers on the Wi‑Fi address is reachable by
 * anyone on that network. Nothing is sent: it opens the connection, listens a moment for the protocol's greeting
 * ([Protocols]) and closes it.
 */
internal class PortScanner(private val timeoutMs: Int = 120, private val parallel: Int = 128, private val bannerMs: Int = 400) {

    /** The phone's own IPv4 addresses on Wi‑Fi or other networks (not 127.0.0.1). */
    fun ownAddresses(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filter { it is Inet4Address && !it.isLoopbackAddress }
    }.getOrDefault(emptyList())

    /** [ports] open on 127.0.0.1, and which of those also answer on the phone's network address. [progress] 0–1. */
    suspend fun scan(ports: Iterable<Int>, progress: (Float) -> Unit = {}): List<PortFinding> = withContext(Dispatchers.IO) {
        val all = ports.toList()
        val loopback = InetAddress.getLoopbackAddress()
        val open = mutableListOf<Int>()
        all.chunked(parallel).forEachIndexed { i, chunk ->
            ensureActive()
            open += coroutineScope { chunk.map { p -> async { p.takeIf { knock(loopback, it, timeoutMs) } } }.awaitAll().filterNotNull() }
            progress(((i + 1) * parallel).coerceAtMost(all.size) / all.size.toFloat())
        }
        val addresses = ownAddresses()
        val network = open.filter { p -> addresses.any { knock(it, p, timeoutMs * 3) } }
        val heard = coroutineScope { open.map { p -> async { listen(loopback, p)?.let { p to it } } }.awaitAll().filterNotNull().toMap() }
        Ports.findings(open, network, heard)
    }

    private fun knock(address: InetAddress, port: Int, timeout: Int): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress(address, port), timeout); true }
    }.getOrDefault(false)

    /** The protocol an open port announces by itself (SSH, FTP, VNC…): it only listens a moment, nothing is written. */
    private fun listen(address: InetAddress, port: Int): String? = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(address, port), timeoutMs * 3)
            s.soTimeout = bannerMs
            val buffer = ByteArray(Protocols.MAX_BANNER)
            val n = s.getInputStream().read(buffer)
            if (n > 0) Protocols.identify(buffer.copyOf(n)) else null
        }
    }.getOrNull()
}
