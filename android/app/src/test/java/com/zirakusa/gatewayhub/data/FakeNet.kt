package com.zirakusa.gatewayhub.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import com.zirakusa.gatewayhub.assistant.agent.AgentStore
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URL
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.Enumeration
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection

/** One https answer; what was asked stays in it. */
class FakeHttps(url: URL, private val status: Int = 200, private val body: String = "", private val headers: Map<String, String> = emptyMap(),
    private val onConnect: () -> Unit = {}) : HttpsURLConnection(url) {
    val sent = ByteArrayOutputStream()
    var written = false
    override fun connect() { onConnect() }
    override fun disconnect() = Unit
    override fun usingProxy() = false
    override fun getCipherSuite() = "fake"
    override fun getLocalCertificates(): Array<Certificate>? = null
    override fun getServerCertificates(): Array<Certificate> = emptyArray()
    override fun getResponseCode() = status
    override fun getHeaderField(name: String): String? = headers[name]
    override fun getContentType(): String? = headers["Content-Type"]
    override fun getInputStream(): InputStream = if (status in 200..299) ByteArrayInputStream(body.toByteArray()) else throw IOException("$status")
    override fun getOutputStream(): OutputStream { written = true; return sent }
}

/** Every connection Arka asks for while a test runs. */
class FakeNet(private val answer: (URL) -> FakeHttps = { FakeHttps(it) }) : AutoCloseable {
    val asked: MutableList<FakeHttps> = Collections.synchronizedList(mutableListOf())
    private val before = NetGate.connect
    init { NetGate.connect = { url -> answer(url).also { asked += it } } }
    override fun close() { NetGate.connect = before }
}

/** An «AndroidKeyStore» in memory: Robolectric has none, and the real one can't be asked what it holds here. */
class FakeKeystore : Provider("AndroidKeyStore", 1.0, "fake") {
    init { put("KeyStore.AndroidKeyStore", Store::class.java.name); put("KeyGenerator.AES", Generator::class.java.name) }

    class Store : KeyStoreSpi() {
        override fun engineGetKey(alias: String, password: CharArray?): Key? = keys[alias]
        override fun engineDeleteEntry(alias: String) { if (broken) throw java.security.KeyStoreException("broken"); keys.remove(alias) }
        override fun engineAliases(): Enumeration<String> = Collections.enumeration(keys.keys.toList())
        override fun engineContainsAlias(alias: String) = alias in keys
        override fun engineSize() = keys.size
        override fun engineIsKeyEntry(alias: String) = alias in keys
        override fun engineIsCertificateEntry(alias: String) = false
        override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
        override fun engineGetCertificate(alias: String): Certificate? = null
        override fun engineGetCreationDate(alias: String): Date? = null
        override fun engineGetCertificateAlias(cert: Certificate?): String? = null
        override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<out Certificate>?) { keys[alias] = key as SecretKey }
        override fun engineSetKeyEntry(alias: String, key: ByteArray?, chain: Array<out Certificate>?) = throw UnsupportedOperationException()
        override fun engineSetCertificateEntry(alias: String?, cert: Certificate?) = throw UnsupportedOperationException()
        override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
        override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
    }

    class Generator : KeyGeneratorSpi() {
        private var alias = ""
        override fun engineInit(random: SecureRandom?) = Unit
        override fun engineInit(size: Int, random: SecureRandom?) = Unit
        override fun engineInit(params: AlgorithmParameterSpec?, random: SecureRandom?) { alias = (params as KeyGenParameterSpec).keystoreAlias }
        override fun engineGenerateKey(): SecretKey = SecretKeySpec(ByteArray(32).also(SecureRandom()::nextBytes), "AES").also { keys[alias] = it }
    }

    companion object {
        val keys = linkedMapOf<String, SecretKey>()
        /** Its entries can't be deleted. */
        var broken = false
        fun install() { keys.clear(); broken = false; Security.removeProvider("AndroidKeyStore"); Security.addProvider(FakeKeystore()) }
        fun remove() { keys.clear(); broken = false; Security.removeProvider("AndroidKeyStore") }
    }
}

/** As when Android starts Arka's process again: nothing of it in memory. */
fun newProcess() {
    CredentialWipe.forgetProcess()
    AgentStore::class.java.getDeclaredField("one").apply { isAccessible = true }.set(null, null)
}

/** The exit set up and on. */
fun openExit(context: Context, address: String = "https://mio.example.dev", model: String = "mi-modelo", key: String = "") {
    check(InternetExit.save(context, address, model, key) == null)
    check(InternetExit.set(context, true))
}

fun chatAnswer(content: String): String = org.json.JSONObject().put("choices", org.json.JSONArray().put(org.json.JSONObject().put("message",
    org.json.JSONObject().put("role", "assistant").put("content", content)))).toString()
