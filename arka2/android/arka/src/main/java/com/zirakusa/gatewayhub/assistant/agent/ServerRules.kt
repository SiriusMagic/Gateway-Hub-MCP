package com.zirakusa.gatewayhub.assistant.agent

import java.net.URI
import org.json.JSONArray
import org.json.JSONObject

/**
 * A remote MCP server the person added by hand (its address comes from the person, never from a model). The optional
 * header value (a token) is not here: it lives sealed in the Keystore. [trusted] are the tools the person lets run
 * without asking; every other tool waits for «Confirmar».
 */
data class RemoteServer(
    val id: Long, val name: String, val url: String, val header: String = "", val on: Boolean = true,
    val trusted: Set<String> = emptySet(),
)

/**
 * Los servidores MCP que la persona añadió en 1.1.x. Arka 2 no se conecta a ninguno: solo se leen para quitarles lo que
 * pudiera ser una clave ([com.zirakusa.gatewayhub.data.CredentialWipe]) sin perder la lista. Puro.
 */
object ServerRules {
    const val MAX_SERVERS = 10
    const val MAX_NAME = 40
    const val MAX_URL = 500
    const val MAX_SECRET = 4000
    /** Headers Arka sets itself, or that would change where or how the request goes. */
    private val reserved = setOf("host", "content-type", "content-length", "accept", "connection", "transfer-encoding",
        "mcp-session-id", "mcp-protocol-version", "cookie", "proxy-authorization", "upgrade", "te", "expect")

    enum class Problem { NAME, URL, NOT_HTTPS, CREDENTIALS_IN_URL, HEADER, SECRET, FULL, SAME_URL }

    /** The address as kept, or why not: HTTPS only, a host, no user:password@ and no #fragment. */
    fun url(text: String): Pair<String?, Problem?> {
        val t = text.trim()
        if (t.isEmpty() || t.length > MAX_URL || t.any { it.isWhitespace() || it.isISOControl() }) return null to Problem.URL
        val u = runCatching { URI(t) }.getOrNull() ?: return null to Problem.URL
        if (!u.scheme.equals("https", ignoreCase = true)) return null to Problem.NOT_HTTPS
        if (u.rawUserInfo != null) return null to Problem.CREDENTIALS_IN_URL
        if (u.host.isNullOrBlank() || u.rawFragment != null) return null to Problem.URL
        return t to null
    }

    /** The address without what could be a token: no query, and cut before a long random-looking piece of its path. */
    fun withoutSecrets(url: String): String {
        val plain = url.substringBefore('?')
        val start = plain.indexOf('/', "https://".length)
        if (start < 0) return plain
        val kept = plain.substring(start + 1).split('/').takeWhile { p -> !(p.length >= 20 && p.any(Char::isDigit) && p.any(Char::isLetter)) }
        return plain.substring(0, start) + "/" + kept.joinToString("/")
    }

    /**
     * The address points at this phone or a private network (localhost, 10.x, 192.168.x, 172.16–31.x, 169.254.x,
     * `.local`, IPv6 ULA/link-local): allowed, but the person is warned, since anything there can answer as a server.
     */
    fun privateHost(url: String): Boolean {
        val host = runCatching { URI(url.trim()).host }.getOrNull()?.lowercase()?.trim('[', ']') ?: return false
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal") ||
            host.endsWith(".lan") || host.endsWith(".home.arpa")) return true
        val v4 = host.split('.').mapNotNull { it.toIntOrNull() }.takeIf { it.size == 4 && host.count { c -> c == '.' } == 3 }
        if (v4 != null) {
            val (a, b) = v4
            return a == 127 || a == 10 || a == 0 || (a == 192 && b == 168) || (a == 172 && b in 16..31) || (a == 169 && b == 254) ||
                (a == 100 && b in 64..127)
        }
        if (':' in host) return host == "::1" || host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80")
        return false
    }

    /** An HTTP header name (RFC 7230 token), not one Arka sets itself; empty means «no header». */
    fun headerOk(name: String) = name.isEmpty() ||
        (name.length <= 60 && name.matches(Regex("[A-Za-z0-9!#$%&'*+.^_`|~-]+")) && name.lowercase() !in reserved)

    fun secretOk(value: String) = value.length <= MAX_SECRET && value.none { it == '\r' || it == '\n' || it == '\u0000' }

    fun problems(server: RemoteServer, secret: String, others: List<RemoteServer>): List<Problem> = buildList {
        if (server.name.isBlank() || server.name.length > MAX_NAME) add(Problem.NAME)
        url(server.url).second?.let(::add)
        if (!headerOk(server.header)) add(Problem.HEADER)
        if (!secretOk(secret) || (server.header.isNotEmpty() && secret.isBlank())) add(Problem.SECRET)
        val rest = others.filter { it.id != server.id }
        if (rest.size >= MAX_SERVERS) add(Problem.FULL)
        if (rest.any { it.url.trimEnd('/').equals(server.url.trim().trimEnd('/'), ignoreCase = true) }) add(Problem.SAME_URL)
    }

    /** The tool's name as the API sees it: `mcp<id>__<tool>` (letters, digits, _ and -, at most 64). */
    fun toolName(server: RemoteServer, tool: String) = "mcp${server.id % 100000}__$tool".replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)

    fun toJson(servers: List<RemoteServer>): String = JSONObject().put("version", 1).put("servers", JSONArray(servers.take(MAX_SERVERS).map {
        JSONObject().put("id", it.id).put("name", it.name).put("url", it.url).put("header", it.header).put("on", it.on)
            .put("trusted", JSONArray(it.trusted.sorted()))
    })).toString()

    /** Damaged entries, and addresses that are no longer valid, are dropped. */
    fun fromJson(text: String?): List<RemoteServer> = runCatching {
        val a = JSONObject(text ?: return emptyList()).optJSONArray("servers") ?: return emptyList()
        (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                val t = o.optJSONArray("trusted") ?: JSONArray()
                RemoteServer(o.getLong("id"), o.getString("name").take(MAX_NAME), url(o.getString("url")).first ?: return@runCatching null,
                    o.optString("header").takeIf(::headerOk) ?: "", o.optBoolean("on", true),
                    (0 until t.length()).map { t.optString(it) }.filter { it.isNotEmpty() }.toSet())
            }.getOrNull()
        }.distinctBy { it.id }.take(MAX_SERVERS)
    }.getOrDefault(emptyList())
}
