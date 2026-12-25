package com.zirakusa.gatewayhub.paginas

import android.content.Context
import android.os.Bundle
import com.zirakusa.gatewayhub.assistant.local.ChannelState
import com.zirakusa.gatewayhub.assistant.local.PhoneMcpApp
import com.zirakusa.gatewayhub.assistant.local.PhoneMcpStatus
import com.zirakusa.gatewayhub.data.LocalApp
import com.zirakusa.gatewayhub.family.FamilyApp
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class AppsConectadasTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun b(vararg v: Pair<String, Any>) = Bundle().apply { for ((k, x) in v) when (x) { is Boolean -> putBoolean(k, x); is String -> putString(k, x); is Int -> putInt(k, x); is Long -> putLong(k, x) } }

    @Test fun cadaAppConSuConexionYSusFrases() {
        FamilyApp(context, "com.zirakusa.sms", "SMS") { m, _ -> if (m == "status") b("enabled" to false, "person_only" to true, "why" to "NEVER", "where" to "SMS › Ajustes") else null }
        val sms = AppsConectadas(context).lista().getJSONObject(0)
        assertEquals("SMS", sms.getString("nombre")); assertEquals("IPC_OFF", sms.getString("estado"))
        sms.getJSONObject("canal").let { c -> assertFalse(c.getBoolean("encendido")); assertTrue(c.getBoolean("soloPersona")); assertEquals("NEVER", c.getString("porque")); assertEquals("SMS › Ajustes", c.getString("donde")) }
        assertTrue(sms.getJSONArray("ejemplos").length() > 0)
        // No dice nada de su conexión: ni encendida ni apagada.
        assertTrue(AppsConectadas.canal(ChannelState(null)).isNull("encendido"))
    }

    /** Cada app conocida con herramientas tiene algo que copiar, y ninguna frase se repite. */
    @Test fun lasFrasesSonDeSuApp() {
        fun frases(p: String) = AppsConectadas.app(PhoneMcpApp(LocalApp(p, "x", "1", null, true, null), PhoneMcpStatus.LISTED)).getJSONArray("ejemplos").let { a -> (0 until a.length()).map(a::getString) }
        for (p in listOf("com.zirakusa.reloj", "com.zirakusa.notas", "com.zirakusa.calculadora", "com.zirakusa.calendario", "com.zirakusa.brujula")) { val f = frases(p); assertTrue(p, f.isNotEmpty()); assertEquals(f.distinct(), f) }
        assertTrue("borra la alarma de las 7" in frases("com.zirakusa.reloj")); assertTrue(frases("otra.app").isEmpty())
    }

    @Test fun soloSeAbrenYConectanLasDeLaFamilia() {
        val otra = FamilyApp(context, "com.zirakusa.copia", "Copia", sameSignature = false) { _, _ -> b("enabled" to true) }
        val sms = FamilyApp(context, "com.zirakusa.sms", "SMS") { _, _ -> b("enabled" to false, "error" to "NEEDS_PERSON", "message" to "Enciéndela tú") }
        val a = AppsConectadas(context)
        assertNull(a.conectar("com.zirakusa.copia", true)); assertFalse(a.abrir("com.zirakusa.copia", false)); assertFalse(a.abrir("com.android.settings", true))
        assertTrue(otra.calls.isEmpty())
        a.conectar("com.zirakusa.sms", true)!!.let { assertFalse(it.getBoolean("encendido")); assertEquals("Enciéndela tú", it.getString("mensaje")) }
        assertEquals(1, sms.count("connect"))
        assertTrue(a.abrir("com.zirakusa.sms", false)); assertEquals("com.zirakusa.sms", shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity.`package`)
        val todas: JSONObject = a.conectarTodas(true)
        assertEquals("SMS", todas.getJSONArray("persona").getJSONObject(0).getString("nombre"))
    }
}
