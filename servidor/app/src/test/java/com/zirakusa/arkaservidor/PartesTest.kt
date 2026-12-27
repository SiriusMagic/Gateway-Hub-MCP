package com.zirakusa.arkaservidor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.InetAddresses
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.arkaservidor.modelo.Descarga
import com.zirakusa.arkaservidor.modelo.Modelos
import com.zirakusa.arkaservidor.modelo.Ofrecido
import com.zirakusa.arkaservidor.red.PermisosDelDirecto
import com.zirakusa.arkaservidor.red.Sitio
import com.zirakusa.telefonoservidor.Tramas
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.w3c.dom.Element

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PartesTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()

    // ——— permisos y puertas del teléfono ———

    @Test fun losPermisosYLoExportadoSonEstos() {
        val p = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS)
        assertEquals(setOf(Manifest.permission.INTERNET, Manifest.permission.ACCESS_NETWORK_STATE, Manifest.permission.WAKE_LOCK, Manifest.permission.FOREGROUND_SERVICE,
            Manifest.permission.FOREGROUND_SERVICE_SPECIAL_USE, Manifest.permission.POST_NOTIFICATIONS,
            Manifest.permission.ACCESS_WIFI_STATE, Manifest.permission.CHANGE_WIFI_STATE, Manifest.permission.NEARBY_WIFI_DEVICES, "${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"), p.requestedPermissions!!.toSet())
        val mios = p.packageName
        assertEquals(listOf("$mios.Pantalla"), p.activities!!.filter { it.exported && it.name.startsWith(mios) }.map { it.name })
        assertTrue(p.services.orEmpty().none { it.exported })
        assertTrue(p.providers.orEmpty().none { it.exported })
        assertEquals(0, app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP)
        // Nada que se despierte con el teléfono.
        assertFalse(File("src/main/AndroidManifest.xml").readText().contains("<receiver"))
    }

    /** En Android 13 y posteriores la ubicación ni se pide; antes del 10 no se pregunta nada. */
    @Test fun losPermisosDelDirecto() {
        assertEquals(listOf(Manifest.permission.NEARBY_WIFI_DEVICES), PermisosDelDirecto.pide(33)); assertEquals(PermisosDelDirecto.pide(33), PermisosDelDirecto.pide(36))
        for (v in 29..32) assertEquals(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), PermisosDelDirecto.pide(v))
        for (v in 26..28) assertTrue(PermisosDelDirecto.pide(v).isEmpty())
        val m = File("src/main/AndroidManifest.xml").readText()
        for (p in listOf("FINE", "COARSE")) assertTrue("ACCESS_${p}_LOCATION\" android:maxSdkVersion=\"32\"" in m)
        assertTrue("NEARBY_WIFI_DEVICES\" android:usesPermissionFlags=\"neverForLocation\"" in m)
        assertFalse(PermisosDelDirecto.hay(app)); assertEquals(1, PermisosDelDirecto.faltan(app).size)
        shadowOf(app as android.app.Application).grantPermissions(Manifest.permission.NEARBY_WIFI_DEVICES)
        assertTrue(PermisosDelDirecto.hay(app)); assertEquals(0, PermisosDelDirecto.faltan(app).size)
    }

    @Test fun sinEncenderNoHayServidorNiAviso() {
        val s = Servidor.de(app)
        assertEquals(Fase.APAGADO, s.mira().value.fase)
        s.ensena()
        assertEquals("", s.mira().value.codigo)
        // Encender sin modelo no llega a abrir nada.
        s.enciende()
        Casa.hasta("se queda apagado") { s.mira().value.aviso == Aviso.MODELO && s.mira().value.fase == Fase.APAGADO }
        s.apaga()
    }

    // ——— red ———

    @Test fun soloLosVecinos() {
        val s = Sitio(InetAddress.getByName("192.168.1.41"), 24)
        for (si in listOf("192.168.1.1", "192.168.1.254")) assertTrue(si, s.vecino(InetAddress.getByName(si)))
        // Ni otra subred, ni internet, ni este mismo teléfono, ni IPv6.
        for (no in listOf("192.168.2.1", "10.0.0.1", "8.8.8.8", "127.0.0.1", "192.168.1.41", "fe80::1")) assertFalse(no, s.vecino(InetAddress.getByName(no)))
        val ancha = Sitio(InetAddress.getByName("172.20.17.5"), 20)
        assertTrue(ancha.vecino(InetAddress.getByName("172.20.31.9"))); assertFalse(ancha.vecino(InetAddress.getByName("172.20.32.9")))
        // Una Wi-Fi que da direcciones de internet no es de casa.
        fun de(vararg d: String): Sitio? {
            val l = android.net.LinkProperties()
            l.setLinkAddresses(d.map { val (a, n) = it.split('/'); android.net.LinkAddress::class.java.getConstructor(InetAddress::class.java, Int::class.javaPrimitiveType).newInstance(InetAddresses.parseNumericAddress(a), n.toInt()) })
            return Sitio.de(l)
        }
        assertEquals("192.168.1.7", de("fe80::1/64", "192.168.1.7/24")?.direccion?.hostAddress)
        for (d in listOf("8.8.4.4/24", "100.64.3.1/24", "169.254.3.3/16", "2803:9810::1/64", "192.168.1.1/32")) assertEquals(d, null, de(d))
        assertEquals(null, Sitio.de(null))
    }

    /** Se pide solo la Wi-Fi, y al perderla o cambiar de dirección se sabe en el acto. */
    @Test fun siCaeLaWifiSeSabe() {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        val visto = ArrayList<String?>()
        val red = com.zirakusa.arkaservidor.red.RedLocal(cm) { visto += it?.direccion?.hostAddress }
        red.empieza()
        assertTrue(red in shadowOf(cm).networkCallbacks)
        fun con(a: String) = android.net.LinkProperties().apply {
            setLinkAddresses(listOf(android.net.LinkAddress::class.java.getConstructor(InetAddress::class.java, Int::class.javaPrimitiveType).newInstance(InetAddresses.parseNumericAddress(a), 24)))
        }
        val casa = org.robolectric.shadows.ShadowNetwork.newInstance(7)
        red.onLinkPropertiesChanged(casa, con("192.168.1.7"))
        red.onLinkPropertiesChanged(casa, con("192.168.1.8"))
        red.onLost(casa)
        assertEquals(listOf("192.168.1.7", "192.168.1.8", null), visto)
        red.acaba()
        assertFalse(red in shadowOf(cm).networkCallbacks)
        val pide = File("src/main/java/com/zirakusa/arkaservidor/red/RedLocal.kt").readText()
        assertTrue("TRANSPORT_WIFI" in pide && "TRANSPORT_CELLULAR" !in pide && "NET_CAPABILITY_NOT_VPN" in pide)
    }

    // ——— calor y batería ———

    @Test fun calorYBateria() {
        fun s(grados: Float, carga: Int = 80, cargando: Boolean = false, termico: Int = 0) = Salud(grados, carga, cargando, termico)
        assertEquals(Ritmo.NORMAL, s(38f).ritmo(Ritmo.NORMAL))
        assertEquals(Ritmo.SUAVE, s(42f).ritmo(Ritmo.NORMAL))
        assertEquals(Ritmo.SUAVE, s(41f).ritmo(Ritmo.SUAVE))
        assertEquals(Ritmo.NORMAL, s(39.9f).ritmo(Ritmo.SUAVE))
        assertEquals(Ritmo.CALOR, s(46f).ritmo(Ritmo.SUAVE))
        assertEquals(Ritmo.CALOR, s(30f, termico = 3).ritmo(Ritmo.NORMAL))
        assertEquals(Ritmo.BATERIA, s(30f, 14).ritmo(Ritmo.NORMAL))
        assertEquals(Ritmo.NORMAL, s(30f, 15).ritmo(Ritmo.NORMAL))
        assertEquals(Ritmo.NORMAL, s(30f, 5, cargando = true).ritmo(Ritmo.NORMAL))
        assertEquals(Ritmo.NORMAL, Salud().ritmo(Ritmo.NORMAL))
    }

    @Test fun memoriaEHilos() {
        val gb = 1024L * 1024 * 1024
        val (chico, medio, grande) = Modelos.OFRECIDOS.map { it.bytes }
        assertTrue(Modelos.cabe(3 * gb, chico)); assertFalse(Modelos.cabe(2 * gb, medio)); assertFalse(Modelos.cabe(4 * gb, grande)); assertTrue(Modelos.cabe(56 * gb / 10, grande))
        assertEquals(8192, Modelos.contexto(37 * gb / 10, chico)); assertEquals(4096, Modelos.contexto(37 * gb / 10, medio)); assertEquals(8192, Modelos.contexto(8 * gb, medio))
        // El de expertos: ni en 8 GB solo, y sí entre dos de 6.
        val lfm = Modelos.OFRECIDOS.last().bytes
        assertFalse(Modelos.cabe(56 * gb / 10, lfm)); fun juntos(m: Long) = Modelos.caben(m) + Modelos.presta(m) - 400L * 1024 * 1024
        assertFalse(juntos(3 * gb) > lfm); assertTrue(juntos(56 * gb / 10) > lfm)
        assertEquals(2, Modelos.hilos(listOf(1800, 1800, 1800, 1800, 1800, 1800, 2200, 2200)))
        assertEquals(4, Modelos.hilos(listOf(1800, 1800, 1800, 1800, 2400, 2400, 2400, 3000)))
        assertEquals(4, Modelos.hilos(List(8) { 1500 })); assertEquals(2, Modelos.hilos(List(4) { 1500 })); assertEquals(4, Modelos.hilos(emptyList()))
    }

    // ——— modelos ———

    private val datos = ByteArray(300_000) { (it * 7).toByte() }
    private fun ofrecido(sha: String = MessageDigest.getInstance("SHA-256").digest(datos).joinToString("") { "%02x".format(it) }) = Ofrecido("m", "M", "a/b", "rev", "m.gguf", datos.size.toLong(), sha)
    private class Falsa(u: URL, val codigo: Int, val cuerpo: ByteArray, val cabeceras: Map<String, String> = emptyMap()) : HttpURLConnection(u) {
        val pedidas = HashMap<String, String>()
        override fun setRequestProperty(k: String, v: String) { pedidas[k] = v }
        override fun getResponseCode() = codigo
        override fun getInputStream(): InputStream = ByteArrayInputStream(cuerpo)
        override fun getHeaderField(n: String?) = cabeceras[n]
        override fun disconnect() = Unit; override fun usingProxy() = false; override fun connect() = Unit
    }
    private fun carpeta() = File(app.cacheDir, "d" + System.nanoTime()).apply { mkdirs() }

    @Test fun descargaSigueYComprueba() {
        val d = carpeta(); val parte = File(d, "p"); val fin = File(d, "f")
        val vistas = ArrayList<Falsa>()
        // Se corta a la mitad…
        assertEquals("RED", assertThrows(Descarga.Fallo::class.java) { Descarga { Falsa(it, 200, datos.copyOf(100_000)) }.baja(ofrecido(), parte, fin, {}, { true }) }.message)
        assertEquals(100_000, parte.length())
        // …y sigue donde iba, por el servidor al que manda Hugging Face.
        Descarga { u -> (if (u.host == "huggingface.co") Falsa(u, 302, ByteArray(0), mapOf("Location" to "https://cas-bridge.xethub.hf.co/x")) else Falsa(u, 206, datos.copyOfRange(100_000, datos.size))).also(vistas::add) }.baja(ofrecido(), parte, fin, {}, { true })
        assertTrue(fin.readBytes().contentEquals(datos)); assertFalse(parte.exists())
        assertEquals("bytes=100000-", vistas.last().pedidas["Range"])
        assertEquals("https://huggingface.co/a/b/resolve/rev/m.gguf", vistas.first().url.toString())
    }

    @Test fun loQueNoCoincideSeBorra() {
        for ((cuerpo, sha) in listOf(datos to "00".repeat(32), ByteArray(datos.size) to null, datos + 1 to null)) {
            val d = carpeta()
            assertEquals("NO_COINCIDE", assertThrows(Descarga.Fallo::class.java) { Descarga { Falsa(it, 200, cuerpo) }.baja(if (sha == null) ofrecido() else ofrecido(sha), File(d, "p"), File(d, "f"), {}, { true }) }.message)
            assertFalse(File(d, "f").exists())
        }
        assertEquals("DEJADA", assertThrows(Descarga.Fallo::class.java) { Descarga { Falsa(it, 200, datos) }.baja(ofrecido(), File(carpeta(), "p"), File(carpeta(), "f"), {}, { false }) }.message)
    }

    @Test fun soloHuggingFace() {
        for (si in listOf("https://huggingface.co/x", "https://cdn-lfs.huggingface.co/x", "https://cas-bridge.xethub.hf.co/x")) assertTrue(si, Descarga.permitida(URL(si)))
        for (no in listOf("http://huggingface.co/x", "https://huggingface.co.malo.com/x", "https://malohuggingface.co/x", "https://hf.co.malo/x", "https://a@huggingface.co/x", "https://huggingface.co:8443/x", "https://192.168.1.1/x")) assertFalse(no, Descarga.permitida(URL(no)))
        var a = 0
        assertEquals("RED", assertThrows(Descarga.Fallo::class.java) { Descarga { a++; Falsa(it, 302, ByteArray(0), mapOf("Location" to "http://192.168.1.1/x")) }.baja(ofrecido(), File(carpeta(), "p"), File(carpeta(), "f"), {}, { true }) }.message)
        assertEquals(1, a)
    }

    @Test fun elArchivoElegido() {
        val m = Modelos(app)
        fun copia(cuerpo: ByteArray) { val u = Uri.parse("content://x/${System.nanoTime()}"); shadowOf(app.contentResolver).registerInputStream(u, ByteArrayInputStream(cuerpo)); m.copiar(u, app.contentResolver, { _, _ -> }, { true }) }
        assertThrows(java.io.IOException::class.java) { copia("PK no soy un modelo".toByteArray()) }
        assertThrows(java.io.IOException::class.java) { copia(ByteArray(0)) }
        assertTrue(m.lista().isEmpty())
        copia("GGUF".toByteArray() + ByteArray(100))
        assertEquals(Modelos.PROPIO, m.elegido); assertEquals(104, m.lista().single().archivo.length())
        m.borrar(Modelos.PROPIO); assertEquals("", m.elegido)
    }

    // ——— textos ———

    @Test fun losDosIdiomas() {
        fun lee(d: String) = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$d/textos.xml")).getElementsByTagName("string").let { n -> (0 until n.length).associate { (n.item(it) as Element).getAttribute("name") to n.item(it).textContent } }
        val en = lee("values"); val es = lee("values-es")
        assertEquals(en.keys, es.keys)
        val hueco = Regex("%\\d\\\$[.\\d]*[sdf]")
        for (k in en.keys) { assertTrue(k, es[k]!!.isNotBlank()); assertEquals(k, hueco.findAll(en[k]!!).map { it.value }.toList(), hueco.findAll(es[k]!!).map { it.value }.toList()) }
        val usados = File("src/main").walk().filter { it.extension in setOf("kt", "xml") && it.name != "textos.xml" }.joinToString { it.readText() }
        for (k in en.keys) assertTrue("sobra $k", usados.contains("R.string.$k") || usados.contains("@string/$k"))
        for (m in Tramas.Motivo.entries) assertTrue(m.name.all { it.isUpperCase() || it == '_' })
    }
}
