package com.zirakusa.gatewayhub.revisar

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ComponentName
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.gatewayhub.Idioma
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** «Revisar una app» contra un Android de mentira: qué se copia, qué se borra y qué se niega. */
@RunWith(RobolectricTestRunner::class)
class RevisorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val taller = File(context.cacheDir, "revisar")
    private lateinit var r: Revisor

    @Before fun antes() { Idioma.en(false); r = Revisor(context, taller, 36) }

    private fun dado(b: ByteArray): Uri = Uri.parse("content://descargas/1").also { shadowOf(context.contentResolver).registerInputStream(it, ByteArrayInputStream(b)) }
    private fun motivo(hacer: () -> Unit) = assertThrows(NoSeRevisa::class.java) { hacer() }.motivo
    private fun instala(paquete: String, nombre: String, base: File? = null, partes: List<File> = emptyList()) {
        val app = ApplicationInfo().apply { packageName = paquete; name = nombre; nonLocalizedLabel = nombre; sourceDir = base?.path; publicSourceDir = base?.path; splitPublicSourceDirs = partes.map { it.path }.toTypedArray() }
        val i = PackageInfo().apply { packageName = paquete; applicationInfo = app; requestedPermissions = arrayOf("android.permission.INTERNET", "android.permission.CAMERA"); requestedPermissionsFlags = intArrayOf(PackageInfo.REQUESTED_PERMISSION_GRANTED, 0) }
        val pm = shadowOf(context.packageManager); pm.installPackage(i)
        val c = ComponentName(paquete, "$paquete.Inicio")
        pm.addOrUpdateActivity(ActivityInfo().apply { packageName = paquete; name = c.className; applicationInfo = app })
        pm.addIntentFilterForActivity(c, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
    }

    @Test fun unArchivoElegidoSeLeeYNoDejaRastro() {
        val o = JSONObject(r.archivo(dado(Material.muestra()), AtomicBoolean()))
        assertEquals("com.ejemplo.linterna", o.getString("paquete")); assertEquals(25_211, o.getInt("bytes"))
        assertEquals(java.security.MessageDigest.getInstance("SHA-256").digest(Material.muestra()).joinToString("") { "%02x".format(it) }, o.getString("sha256"))
        assertFalse(taller.exists())
        val id = o.getInt("id")
        assertEquals(2, JSONObject(r.lista(id, "clases", "", 0)).getInt("total")); assertTrue("com.ejemplo.linterna" in r.texto(id))
        // Otra revisión: la anterior ya no contesta, para no mezclar una app con otra.
        r.archivo(dado("no".toByteArray()), AtomicBoolean())
        assertEquals(NoSeRevisa.Motivo.OTRA, motivo { r.texto(id) })
    }

    @Test fun soloLoQueDaElSelector() {
        val privado = File(context.filesDir, "x.apk").apply { writeBytes(Material.muestra()) }
        assertEquals(NoSeRevisa.Motivo.NO_SE_ABRE, motivo { r.archivo(Uri.fromFile(privado), AtomicBoolean()) })
        assertThrows(Parado::class.java) { r.archivo(dado(Material.muestra()), AtomicBoolean(true)) }
        assertFalse(taller.exists())
    }

    @Test fun unaAppInstaladaSeLeeDondeEsta() {
        val base = Material.enDisco(Material.muestra())
        instala("com.ejemplo.linterna", "Linterna", base)
        val o = JSONObject(r.instalada("com.ejemplo.linterna", AtomicBoolean()))
        assertEquals("Linterna", o.getString("nombre")); assertEquals(base.length(), o.getLong("bytes")); assertTrue(base.exists())
        val internet = (0 until o.getJSONArray("poderes").length()).map { o.getJSONArray("poderes").getJSONObject(it) }.associateBy { it.getString("id") }
        assertTrue(internet["internet"]!!.getBoolean("concedido")); assertFalse(internet["leer_sms"]!!.getBoolean("concedido"))
        // Lo que ve Android y no estaba en el archivo se añade.
        assertTrue("camara" in internet)
        assertEquals(NoSeRevisa.Motivo.NO_ESTA, motivo { r.instalada("com.no.esta", AtomicBoolean()) })
    }

    @Test fun lasInstaladasPorSuNombre() {
        instala("com.whatsapp", "WhatsApp"); instala("com.ejemplo.a", "Árbol\u202E")
        assertEquals(listOf("Árbol", "WhatsApp"), JSONArray(r.apps()).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("nombre") } }.filter { it in setOf("Árbol", "WhatsApp") })
        assertEquals("com.whatsapp", r.busca("guasap")); assertEquals("com.whatsapp", r.busca("la app de WhatsApp")); assertEquals("", r.busca("cosa que no está"))
        assertEquals("com.whatsapp", r.busca("¿Qué puede hacer la app WhatsApp y llama a Ana?")); assertEquals("com.whatsapp", r.busca("enciende la linterna y analiza la app WhatsApp"))
    }

    @Test fun quienMandaAhora() {
        fun papel(id: String) = JSONArray(r.activas()).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == id } }
        assertEquals(0, papel("ACCESIBILIDAD").getJSONArray("apps").length()); assertTrue(papel("ACCESIBILIDAD").getBoolean("sabe"))
        instala("com.ejemplo.linterna", "Linterna", Material.enDisco(Material.muestra()))
        Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, "com.ejemplo.linterna/.Ayuda:com.otra.oculta/com.otra.Servicio")
        val apps = papel("ACCESIBILIDAD").getJSONArray("apps")
        // La que Android no deja ver también sale, con su paquete.
        assertEquals(listOf("Linterna", "com.otra.oculta"), (0 until 2).map { apps.getJSONObject(it).getString("nombre") })
        assertEquals(1, JSONObject(r.instalada("com.ejemplo.linterna", AtomicBoolean())).getJSONArray("activa").length())
    }

    @Test fun laMismaFirmaSoloSiAndroidLaComprobo() {
        // Android contestó sin decir quién firmó: no se sabe, que no es lo mismo que «mala».
        assertEquals(null, Revisor.firmaBuena(false, true, 0)); assertEquals(null, Revisor.firmaBuena(true, false, 0))
        assertEquals(false, Revisor.firmaBuena(false, false, 0)); assertEquals(true, Revisor.firmaBuena(false, true, 1))
        assertEquals(null, Revisor.mismaFirma(emptyList(), listOf("a"))); assertEquals(null, Revisor.mismaFirma(listOf("a"), emptyList()))
        assertEquals(true, Revisor.mismaFirma(listOf("b", "a"), listOf("a"))); assertEquals(false, Revisor.mismaFirma(listOf("b"), listOf("a")))
    }

    @Test fun laNuevaParaALaAnterior() {
        val uno = r.turno(); val dos = r.turno()
        assertTrue(uno.get()); assertFalse(dos.get()); r.parar(); assertTrue(dos.get())
    }
}
