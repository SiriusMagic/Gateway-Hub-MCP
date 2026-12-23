package com.zirakusa.gatewayhub.data

import android.content.Context
import java.io.IOException
import java.net.URI
import java.net.URL
import java.net.URLConnection
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.HttpsURLConnection

/**
 * The only door to the network: no other file of Arka opens a connection (a test checks it). Two ways out, both https:
 *  - [exit]: «Salida a internet» (the person's own address, and the MCP servers they added). It opens nothing while the
 *    exit is off or the old credentials have not been deleted, and never follows a redirect.
 *  - [models]: Hugging Face, only for what the person taps (search, download). No key ever goes there; a redirect is
 *    followed only to another https address of Hugging Face ([hubHost]).
 */
internal object NetGate {
    /** How a connection is made; tests count and answer here. */
    internal var connect: (URL) -> URLConnection = { it.openConnection() }
    private const val MAX_REDIRECTS = 5
    private val active: MutableSet<HttpsURLConnection> = ConcurrentHashMap.newKeySet()

    private fun open(url: URL): HttpsURLConnection {
        if (url.protocol != "https" || url.userInfo != null) throw IOException("NOT_HTTPS")
        return (connect(url) as? HttpsURLConnection ?: throw IOException("NOT_HTTPS")).apply { instanceFollowRedirects = false }
    }

    /**
     * One request of the exit. [prepare] sets it up (method, times, headers: never the person's words), [read] reads the
     * answer. What is written is only an [ExitBody], which only exists filtered; the switch is looked at again after
     * connecting, before anything is written.
     */
    fun <T> exit(context: Context, url: URL, body: ExitBody, prepare: (HttpsURLConnection) -> Unit, read: (HttpsURLConnection) -> T): T {
        if (!InternetExit.on(context)) throw InternetExit.Failed(InternetExit.Failure.OFF)
        val connection = open(url)
        active += connection
        try {
            prepare(connection)
            connection.doOutput = true
            connection.connect()
            if (!InternetExit.on(context)) throw InternetExit.Failed(InternetExit.Failure.OFF)
            connection.outputStream.use { it.write(body.bytes) }
            return read(connection)
        } finally {
            active -= connection
            connection.disconnect()
        }
    }

    /** «Apagar»: what was under way is cut (off the main thread: closing a socket is network too). */
    fun cutExit() {
        val open = active.toList()
        if (open.isNotEmpty()) Thread { open.forEach { runCatching { it.disconnect() } } }.start()
    }

    /** Hugging Face and its download servers. */
    fun hubHost(url: URL): Boolean = url.protocol == "https" && url.port in setOf(-1, 443) && url.userInfo == null &&
        url.host.lowercase().let { h -> HUB.any { h == it || h.endsWith(".$it") } }

    private val HUB = listOf("huggingface.co", "hf.co")

    /** A request to Hugging Face with its redirects followed; the caller reads the status and disconnects. */
    fun models(url: URL, prepare: (HttpsURLConnection) -> Unit = {}): HttpsURLConnection {
        var next = url
        repeat(MAX_REDIRECTS + 1) {
            if (!hubHost(next)) throw IOException("HOST_REFUSED")
            val connection = open(next).also(prepare)
            val redirect = try { connection.responseCode in REDIRECTS } catch (e: IOException) { connection.disconnect(); throw e }
            if (!redirect) return connection
            val to = connection.getHeaderField("Location")
            connection.disconnect()
            next = runCatching { URI(next.toString()).resolve(to).toURL() }.getOrNull() ?: throw IOException("REDIRECT")
        }
        throw IOException("REDIRECT")
    }

    private val REDIRECTS = setOf(301, 302, 303, 307, 308)
}
