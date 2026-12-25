package com.zirakusa.arkaservidor.motor

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.zirakusa.arkaservidor.Casa
import com.zirakusa.arkaservidor.Papeles
import com.zirakusa.arkaservidor.red.Cerebro
import com.zirakusa.arkaservidor.red.Emparejados
import com.zirakusa.arkaservidor.red.Escucha
import com.zirakusa.arkaservidor.red.Puerta
import com.zirakusa.arkaservidor.red.Tls
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.Tramas
import com.zirakusa.telefonoservidor.cliente.Destino
import com.zirakusa.telefonoservidor.cliente.FalloDelServidor
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Todo junto y de verdad: el cliente de Arka, TLS, el servidor y el modelo. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PorLaRedTest {
    @Test fun deArkaAlModeloYVuelta() {
        val dir = File(System.getProperty("motor.x86")!!)
        Motor.preparar({ System.load(File(dir, "libarka_motor.so").path) }, arrayOf(File(dir, "bin/libggml-cpu-icelake.so").path))
        val motor = Motor.abrir(System.getProperty("motor.modelo")!!, 4096, 4)
        val cerebro = object : Cerebro {
            override fun estado() = JSONObject().put("nombre", "El viejo").put("modelo", "De verdad").put("contexto", motor.contexto)
            override fun generar(quien: String, peticion: ByteArray, oyente: Oyente) = motor.generar(quien, peticion, oyente)
            override fun parar() = motor.parar()
        }
        val papeles = Papeles.buenos; val puerta = Puerta()
        val emparejados = Emparejados(ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("deverdad", 0))
        val escucha = Escucha(Casa.aqui, 0, Tls.contexto(papeles.clave, papeles.certificado), { it.isLoopbackAddress }, emparejados, puerta, cerebro, { _, si -> si.complete(true) })
        try {
            val a = Destino("127.0.0.1", escucha.puerto, papeles.huella)
            val token = Casa.llama().emparejar(CodigoDeEmparejar("127.0.0.1", escucha.puerto, papeles.huella, puerta.nuevo()), "Arka") {}.first

            // Tal como la escribe `peticion()` en src/arka/servidor.ts, con lo que manda el chat de fábrica.
            val chat = """{"temperature":0,"top_p":0.95,"top_k":40,"min_p":0.05,"typical_p":1,"xtc_threshold":0.1,"xtc_probability":0,"penalty_repeat":1,"penalty_freq":0,"penalty_present":0,"penalty_last_n":64,"n_predict":-1,"seed":-1,"enable_thinking":false,"stop":[],
                "messages":[{"role":"system","content":"Contesta en español, con una frase."},{"role":"user","content":"¿Cuál es la capital de Francia?"}]}"""
            val oido = StringBuilder(); val t0 = System.nanoTime(); var primera = 0L
            val r = Casa.llama().generar(a, token, chat.toByteArray()) { tipo, d -> if (tipo == Tramas.TROZO) { if (primera == 0L) primera = System.nanoTime() - t0; oido.append(d.optString("c")) } }
            println("  «${r.getString("content")}»; primera palabra ${primera / 1_000_000} ms, todo ${(System.nanoTime() - t0) / 1_000_000} ms; ${r.getInt("escritos")} escritos en ${r.getInt("escribir_ms")} ms")
            assertTrue(r.getString("content").contains("Par")); assertEquals(r.getString("content"), oido.toString())

            // Lo que no cabe se dice por su nombre.
            val largo = JSONObject(chat).apply { getJSONArray("messages").getJSONObject(1).put("content", "palabra ".repeat(8000)) }
            assertEquals("CONTEXTO", runCatching { Casa.llama().generar(a, token, largo.toString().toByteArray()) { _, _ -> } }.exceptionOrNull()?.message)

            // Arka corta a media respuesta: el modelo para, y el siguiente entra enseguida.
            val cuenta = JSONObject(chat).apply { getJSONArray("messages").getJSONObject(1).put("content", "Cuenta del 1 al 300 separado por comas.") }.toString().toByteArray()
            val llamada = Casa.llama(); val empezo = CountDownLatch(5); val acabo = CompletableFuture<String>()
            thread { try { llamada.generar(a, token, cuenta) { t, _ -> if (t == Tramas.TROZO) empezo.countDown() }; acabo.complete("fin") } catch (e: FalloDelServidor) { acabo.complete(e.motivo) } }
            assertTrue(empezo.await(60, TimeUnit.SECONDS))
            llamada.cortar(); val t1 = System.nanoTime()
            assertEquals("CUT", acabo.get(5, TimeUnit.SECONDS))
            Casa.hasta("deja de escribir") { !escucha.ocupada }
            println("  cortar: ${(System.nanoTime() - t1) / 1_000_000} ms hasta que el modelo para")
            assertTrue(Casa.llama().generar(a, token, chat.toByteArray()) { _, _ -> }.getString("content").contains("Par"))
        } finally { escucha.apagar(); motor.soltar() }
    }
}
