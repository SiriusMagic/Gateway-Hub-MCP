package com.zirakusa.gatewayhub.assistant.security

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Knocks on this phone's own ports, only at 127.0.0.1: the address is fixed here and nobody can give it another. So it
 * can't tell whether an open port also answers on the Wi‑Fi, and the page says so. It opens no port. Nothing is sent: it opens the connection, listens a moment for the protocol's greeting
 * ([Protocols]) and closes it. A port counts as open only when it answers twice, and never when the answer was the
 * scanner's own ([toItself], [answered]).
 */
internal class PortScanner(private val timeoutMs: Int = 120, private val parallel: Int = 128, private val bannerMs: Int = 400,
    private val settle: suspend () -> Unit = { delay(SETTLE_MS) }) {

    /** [ports] open on 127.0.0.1. [progress] 0–1. */
    suspend fun scan(ports: Iterable<Int>, progress: (Float) -> Unit = {}): List<PortFinding> = withContext(Dispatchers.IO) {
        val all = ports.toList()
        val candidates = mutableListOf<Int>()
        all.chunked(parallel).forEachIndexed { i, chunk ->
            ensureActive()
            candidates += answered(coroutineScope { chunk.map { p -> async { knock(p, timeoutMs) } }.awaitAll().filterNotNull() })
            progress(((i + 1) * parallel).coerceAtMost(all.size) / all.size.toFloat())
        }
        // Seen once is not open: with the other connections closed, each one is asked again, alone.
        if (candidates.isNotEmpty()) settle()
        val open = candidates.filter { p -> ensureActive(); knock(p, timeoutMs * 3) != null }
        val heard = coroutineScope { open.map { p -> async { listen(p)?.let { p to it } } }.awaitAll().filterNotNull().toMap() }
        Ports.findings(open, emptyList(), heard)
    }

    /** The connection itself, as this side sees it: its own port and the one it reached. */
    internal data class Pair(val local: Int, val remote: Int)

    /** Opens and closes a connection to [port]; null when nobody answers, or when who answered was this same socket. */
    private fun knock(port: Int, timeout: Int): Pair? = runCatching {
        Socket().use { it.connect(InetSocketAddress(ESTE_TELEFONO, port), timeout); if (toItself(it)) null else Pair(it.localPort, port) }
    }.getOrNull()

    /** The protocol an open port announces by itself (SSH, FTP, VNC…): it only listens a moment, nothing is written. */
    private fun listen(port: Int): String? = runCatching {
        Socket().use { s ->
            s.connect(InetSocketAddress(ESTE_TELEFONO, port), timeoutMs * 3)
            if (toItself(s)) return@use null
            s.soTimeout = bannerMs
            val buffer = ByteArray(Protocols.MAX_BANNER)
            val n = s.getInputStream().read(buffer)
            if (n > 0) Protocols.identify(buffer.copyOf(n)) else null
        }
    }.getOrNull()

    internal companion object {
        private val ESTE_TELEFONO: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        /** Time for the first pass's connections to be gone before asking again. */
        const val SETTLE_MS = 300L

        /**
         * Android gives each outgoing connection a port of its own; when it is the very port being tried, TCP lets the
         * socket connect to itself (simultaneous open) and a closed port looks open.
         */
        fun toItself(s: Socket) = s.localPort == s.port && s.localAddress == s.inetAddress

        /** The ports that answered, without those where two of the scanner's own connections met each other. */
        fun answered(pairs: List<Pair>): List<Int> = pairs.toSet().let { all -> pairs.filter { Pair(it.remote, it.local) !in all }.map { it.remote } }
    }
}
