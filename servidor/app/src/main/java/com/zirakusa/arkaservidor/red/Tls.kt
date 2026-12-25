package com.zirakusa.arkaservidor.red

import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager

/** El TLS de la plataforma, sin nada propio: solo se elige la versión y la clave. */
object Tls {
    /** 1.3 siempre que los dos lo tengan; 1.2 solo si a uno le falta (Android 8 y 9), y entonces con las cifras de 1.3. */
    fun ajusta(s: SSLSocket) {
        val sabe = s.supportedProtocols
        s.enabledProtocols = listOf("TLSv1.3", "TLSv1.2").filter { it in sabe }.toTypedArray()
        s.enabledCipherSuites = s.supportedCipherSuites.filter { it.startsWith("TLS_AES") || it.startsWith("TLS_CHACHA20") || it.startsWith("TLS_ECDHE_ECDSA") && ("GCM" in it || "CHACHA20" in it) }.toTypedArray()
    }

    fun contexto(clave: PrivateKey, certificado: X509Certificate): SSLContext = SSLContext.getInstance("TLS").apply {
        init(arrayOf(object : X509ExtendedKeyManager() {
            override fun chooseEngineServerAlias(tipo: String?, de: Array<out Principal>?, e: SSLEngine?) = ALIAS
            override fun chooseServerAlias(tipo: String?, de: Array<out Principal>?, s: Socket?) = ALIAS
            override fun getServerAliases(tipo: String?, de: Array<out Principal>?) = arrayOf(ALIAS)
            override fun chooseClientAlias(tipos: Array<out String>?, de: Array<out Principal>?, s: Socket?): String? = null
            override fun getClientAliases(tipo: String?, de: Array<out Principal>?): Array<String>? = null
            override fun getCertificateChain(alias: String?) = arrayOf(certificado)
            override fun getPrivateKey(alias: String?) = clave
        }), null, null)
    }

    private const val ALIAS = "servidor"
}
