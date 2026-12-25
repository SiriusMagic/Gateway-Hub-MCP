package com.zirakusa.gatewayhub.paginas

import android.content.Context
import com.zirakusa.gatewayhub.assistant.agent.AgentStore
import com.zirakusa.gatewayhub.chat.Estado
import com.zirakusa.gatewayhub.chat.Frases
import com.zirakusa.gatewayhub.chat.HiloDeArka
import com.zirakusa.gatewayhub.chat.OrdenesDelChat
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Las páginas «Memoria» y «Frases», y «recuerda que…» dicho en el chat. */
@RunWith(RobolectricTestRunner::class)
class MemoriaYFrasesTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val paginas by lazy { PaginasDeArka(app) }
    private fun datos(j: String) = JSONObject(j).getJSONArray("datos").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("texto") } }
    private fun id(j: String) = JSONObject(j).getJSONArray("datos").getJSONObject(0).getString("id")

    private val hilo by lazy { HiloDeArka.crear(app) {} }
    /** En el hilo de Arka, como en la app. */
    private fun <T> chat(hacer: (OrdenesDelChat) -> T): T {
        val fin = CompletableFuture<T>()
        hilo.en(hacer) { r -> r.fold({ fin.complete(it) }, { fin.completeExceptionally(it) }) }
        return fin.get(10, TimeUnit.SECONDS)
    }

    @After fun cierra() = hilo.cerrar()
    @Before fun limpia() { AgentStore.get(app).run { forgetAll(); switchMemory(true) }; Frases.olvidaElProceso() }

    @Test fun recuerdaQueSeGuardaDeVerdad() {
        for (t in listOf("recuerda que soy zurdo", "guarda en tu memoria que mi hija se llama Ana")) {
            assertTrue(t, chat { it.entiende(t, "a") })
            assertEquals(t, Estado.HECHO, chat { it.atender(t, false, "a") }.single().estado)
        }
        assertEquals(listOf("mi hija se llama ana", "soy zurdo"), datos(paginas.memoria()).map(String::lowercase))
        // Lo que hay que hacer sigue siendo una nota (aquí no hay Notas: no se guarda en otro sitio a escondidas).
        for (t in listOf("recuerda que mañana compro pan", "recuerda que tengo cita el lunes", "recuerda comprar leche"))
            assertEquals(t, Estado.FALLO, chat { it.atender(t, false, "a") }.single().estado)
        assertTrue("zurdo" in paginas.memoriaParaElModelo())
        assertEquals("", JSONObject(paginas.encenderMemoria(false)).getString("problema"))
        assertEquals("", paginas.memoriaParaElModelo())
        assertEquals(2, datos(paginas.memoria()).size)
        // Le habla al modelo de esta conversación: ni nota ni memoria.
        for (t in listOf("recuerda que te pedí un resumen", "Recuerda que ya te dije que no", "recuerda que eres mi profesor", "recuerda que me dijiste otra cosa", "recuerda que estamos hablando de París",
            "recuerda que quiero que respondas corto", "recuerda que debes contestar en inglés", "oye, recuerda que no puedes usar tablas", "recuerda que hablamos de mi viaje"))
            assertFalse(t, chat { it.entiende(t, "a") })
    }

    @Test fun seCorrigeYSeOlvida() {
        assertEquals("VACIO", JSONObject(paginas.guardarRecuerdo("", "  ")).getString("problema"))
        val j = paginas.guardarRecuerdo("", "Vivo en Quito")
        assertEquals("YA_ESTA", JSONObject(paginas.guardarRecuerdo("", "vivo en quito")).getString("problema"))
        assertEquals(listOf("Vivo en Cuenca"), datos(paginas.guardarRecuerdo(id(j), "Vivo en Cuenca")))
        paginas.guardarRecuerdo("", "Tengo un gato")
        assertEquals(listOf("Vivo en Cuenca"), datos(paginas.olvidarRecuerdo(id(paginas.memoria()))))
        assertTrue(datos(paginas.olvidarRecuerdo("")).isEmpty())
    }

    @Test fun lasFrasesDeLaPaginaValenEnElChat() {
        val f = JSONObject(paginas.ensenar("dame luz porfa", "lucia.flashlight_on"))
        assertEquals("", f.getString("problema")); assertEquals("Sistema", f.getJSONArray("ensenadas").getJSONObject(0).getString("app"))
        assertTrue(chat { it.entiende("dame luz porfa", "a") })
        assertEquals("NOT_ALLOWED", JSONObject(paginas.ensenar("avisa en casa", "lucia.call")).getString("problema"))
        paginas.noEsOrden("dame luz porfa"); assertFalse(chat { it.entiende("dame luz porfa", "a") })
        assertEquals(0, JSONObject(paginas.olvidarFrase("", "dame luz porfa")).getJSONArray("charla").length())
        assertFalse("\"lucia.call\"" in paginas.ordenes() || "\"lucia.message_send\"" in paginas.ordenes())
    }
}
