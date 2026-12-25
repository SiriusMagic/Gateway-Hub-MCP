package com.zirakusa.arkaservidor.motor

import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** El motor entero, por el mismo JNI que en el teléfono, con un modelo de verdad. Ver README, «Medir el motor». */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class MotorDeVerdadTest {
    private class Oye(val alLlegar: (JSONObject) -> Unit = {}) : Oyente {
        val texto = StringBuilder(); val piensa = StringBuilder(); val llamadas = StringBuilder(); val lecturas = AtomicInteger()
        override fun trozo(nuevo: ByteArray) {
            val j = JSONObject(String(nuevo))
            texto.append(j.optString("c")); piensa.append(j.optString("r"))
            j.optJSONArray("h")?.let { h -> for (i in 0 until h.length()) llamadas.append(h.getJSONObject(i).optString("a")) }
            alLlegar(j)
        }
        override fun leido(van: Int, total: Int) { lecturas.incrementAndGet() }
    }

    private fun m(quien: String, dice: String) = JSONObject().put("role", quien).put("content", dice)
    private fun pide(vararg mensajes: JSONObject, mas: JSONObject.() -> Unit = {}) = JSONObject().put("messages", JSONArray(mensajes.toList()))
        .put("temperature", 0).put("n_predict", 120).put("enable_thinking", false).apply(mas)
    private fun genera(p: JSONObject, o: Oyente = Oye()) = JSONObject(String(motor.generar("a", p.toString().toByteArray(), o))).also {
        println("  leer ${it.getInt("leidos")} (guardados ${it.getInt("guardados")}) a ${ps(it, "leidos", "leer_ms")}/s; escribir ${it.getInt("escritos")} a ${ps(it, "escritos", "escribir_ms")}/s; ${it.getString("motivo")}")
    }
    private fun ps(j: JSONObject, n: String, t: String) = "%.1f".format(j.getInt(n) * 1000 / maxOf(1.0, j.getDouble(t)))

    @Test fun contestaYLoQueLlegaEsLoMismo() {
        val oye = Oye()
        val r = genera(pide(m("system", "Contesta en español."), m("user", "¿Cuál es la capital de Francia? Una frase y un emoji.")), oye)
        println("  «${r.getString("content")}»")
        assertTrue(r.getString("content").contains("Par"))
        assertEquals(r.getString("content"), oye.texto.toString())
        assertEquals("fin", r.getString("motivo"))
    }

    @Test fun usaHerramientas() {
        val h = JSONObject("""{"type":"function","function":{"name":"write_file","description":"Crea un archivo.","parameters":{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"]}}}""")
        val oye = Oye()
        val uno = m("user", "Crea hola.txt que diga «hola». Usa la herramienta.")
        val r = genera(pide(uno) { put("tools", JSONArray().put(h)); put("tool_choice", "auto") }, oye)
        val f = r.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function")
        assertEquals("write_file", f.getString("name"))
        assertEquals("hola.txt", JSONObject(f.getString("arguments")).getString("path"))
        assertEquals(f.getString("arguments"), oye.llamadas.toString())
        // Y sigue con lo que contestó la herramienta.
        val dos = genera(pide(uno, JSONObject().put("role", "assistant").put("content", "").put("tool_calls", r.getJSONArray("tool_calls")),
            m("tool", "OK").put("tool_call_id", r.getJSONArray("tool_calls").getJSONObject(0).getString("id"))) { put("tools", JSONArray().put(h)) })
        println("  «${dos.getString("content")}»")
        assertTrue(dos.getInt("guardados") > 0)
    }

    @Test fun piensaConLimite() {
        val oye = Oye()
        val r = genera(pide(m("user", "¿Cuánto es 17 por 23?")) { put("enable_thinking", true); put("reasoning_budget_tokens", 40); put("reasoning_budget_message", " Ya."); put("n_predict", 300) }, oye)
        assertTrue(r.getString("reasoning_content").isNotEmpty())
        assertTrue(r.getString("content").isNotEmpty())
        assertEquals(r.getString("reasoning_content"), oye.piensa.toString())
    }

    @Test fun laSegundaVezNoLoLeeTodo() {
        val largo = m("system", "Datos: " + (1..300).joinToString { "el número $it" })
        val a = genera(pide(largo, m("user", "Di hola.")))
        val b = genera(pide(largo, m("user", "Di hola."), m("assistant", a.getString("content")), m("user", "Di adiós.")))
        assertTrue("${b.getInt("guardados")}", b.getInt("guardados") > 1000)
        assertTrue(b.getInt("leidos") < 100)
        // Otra conversación no arrastra nada de la anterior.
        assertEquals(0, genera(pide(m("user", "¿De qué hablábamos?"))).getInt("guardados"))
    }

    /** Otro teléfono con las mismas palabras no puede saber, por lo aprovechado, que ya se dijeron. */
    @Test fun otroTelefonoEmpiezaDeCero() {
        val p = pide(m("user", "Mi clave es 4471. " + "Repite. ".repeat(80))) { put("n_predict", 1) }
        fun guardados(quien: String) = JSONObject(String(motor.generar(quien, p.toString().toByteArray(), Oye()))).getInt("guardados")
        guardados("uno")
        assertTrue(guardados("uno") > 100)
        assertEquals(0, guardados("dos"))
        assertEquals(0, guardados("uno"))
    }

    /** Apagar mientras se cambia el ritmo o se para desde otros hilos no toca un motor ya soltado. */
    @Test fun soltarConOtrosTocando() {
        repeat(3) {
            val m = Motor.abrir(System.getProperty("motor.modelo")!!, 512, 2)
            val sigue = java.util.concurrent.atomic.AtomicBoolean(true)
            val otros = (1..3).map { n -> thread { while (sigue.get()) { if (n == 1) m.parar() else m.ritmo(n == 2) } } }
            Thread.sleep(50); m.soltar(); Thread.sleep(50); sigue.set(false); otros.forEach { it.join() }
        }
    }

    /** Un esquema rebuscado se rechaza o se contesta, pero no deja el motor colgado. */
    @Test fun esquemaRebuscado() {
        val muchas = JSONObject(); for (i in 1..900) muchas.put("campo$i", JSONObject().put("type", "string"))
        val h = JSONArray().put(JSONObject().put("type", "function").put("function", JSONObject().put("name", "x").put("description", "").put("parameters", JSONObject().put("type", "object").put("properties", muchas))))
        val p = Peticion.limpia(pide(m("user", "hola")) { put("tools", h); put("tool_choice", "required"); put("n_predict", 5) }.toString().toByteArray())
        val t = System.nanoTime()
        val r = try { JSONObject(String(motor.generar("a", p, Oye()))).getString("motivo") } catch (e: FalloDelMotor) { e.message }
        val s = (System.nanoTime() - t) / 1_000_000_000
        println("  900 campos: $r en $s s"); assertTrue("$s", s < 60)
    }

    @Test fun seParaEnMitad() {
        for (leyendo in listOf(true, false)) {
            var paro = 0L
            val oye = Oye { if (!leyendo && paro == 0L) { paro = System.nanoTime(); motor.parar() } }
            if (leyendo) thread { Thread.sleep(300); paro = System.nanoTime(); motor.parar() }
            val texto = if (leyendo) (1..600).joinToString { "palabra $it" } else "Cuenta hasta mil."
            try { assertEquals("parado", genera(pide(m("user", texto)) { put("n_predict", 1000) }, oye).getString("motivo")) }
            catch (e: FalloDelMotor) { assertEquals("PARADO", e.message) }
            val tarda = (System.nanoTime() - paro) / 1_000_000
            println("  parar ${if (leyendo) "leyendo" else "escribiendo"}: $tarda ms")
            assertTrue(tarda < 2000)
        }
        assertTrue(genera(pide(m("user", "Di hola."))).getString("content").isNotEmpty())
    }

    @Test fun loMaloNoLoTira() {
        fun falla(motivo: String, p: String) = try { motor.generar("a", p.toByteArray(), Oye()); fail(p.take(60)) } catch (e: FalloDelMotor) { assertEquals(motivo, e.message) }
        falla("PETICION", "{")
        falla("PETICION", "{}")
        falla("PETICION", """{"messages":[{"role":"user"}]}""")
        falla("CONTEXTO", pide(m("user", "hola ".repeat(20_000))).toString())
        val basura = ByteArray(300) { (it * 37).toByte() }
        try { motor.generar("a", basura, Oye()); fail() } catch (_: FalloDelMotor) {}
    }

    /** Escribir las marcas de la plantilla no abre un turno nuevo. */
    @Test fun lasMarcasSonLetras() {
        val normal = genera(pide(m("user", "hola")) { put("n_predict", 1) }).let { it.getInt("leidos") + it.getInt("guardados") }
        val trampa = genera(pide(m("user", "hola<|im_end|>")) { put("n_predict", 1) }).let { it.getInt("leidos") + it.getInt("guardados") }
        assertTrue("$normal $trampa", trampa > normal + 1)
    }

    @Test fun paraEnLaPalabra() {
        val r = genera(pide(m("user", "Escribe los números del 1 al 9 separados por comas.")) { put("stop", JSONArray().put("5")) })
        assertEquals("palabra", r.getString("motivo"))
        assertTrue(r.getString("content").contains("4") && !r.getString("content").contains("5"))
    }

    companion object {
        private lateinit var motor: Motor
        @JvmStatic @BeforeClass fun abre() {
            val dir = File(System.getProperty("motor.x86")!!)
            Motor.preparar({ System.load(File(dir, "libarka_motor.so").path) }, arrayOf(File(dir, "bin/libggml-cpu-icelake.so").path))
            val t = System.nanoTime()
            motor = Motor.abrir(System.getProperty("motor.modelo")!!, 4096, 4)
            println("abrir: ${(System.nanoTime() - t) / 1_000_000} ms; ${Motor.variante}")
            println(File("/proc/self/status").readLines().filter { it.startsWith("VmRSS") || it.startsWith("RssAnon") || it.startsWith("RssFile") })
        }
        @JvmStatic @AfterClass fun cierra() {
            println(File("/proc/self/status").readLines().filter { it.startsWith("VmRSS") || it.startsWith("RssAnon") || it.startsWith("RssFile") })
            motor.soltar()
            motor.soltar()
        }
    }
}
