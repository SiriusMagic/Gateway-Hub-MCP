package com.zirakusa.arkaservidor

import com.zirakusa.arkaservidor.motor.Peticion
import com.zirakusa.telefonoservidor.B64
import com.zirakusa.telefonoservidor.CodigoDeEmparejar
import com.zirakusa.telefonoservidor.CodigoDeEmparejar.Problema
import com.zirakusa.telefonoservidor.RedDirecta
import com.zirakusa.telefonoservidor.Tramas
import java.io.File
import java.net.InetAddress
import java.util.Random
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class ReglasTest {
    private val bueno = CodigoDeEmparejar("192.168.1.41", 41234, ByteArray(32) { it.toByte() }, ByteArray(16) { (it * 3).toByte() })

    // ——— el QR ———

    @Test fun elCodigoVaYVuelve() {
        val c = CodigoDeEmparejar.lee(" ${bueno.escrito()}\n")
        assertEquals("192.168.1.41", c.direccion); assertEquals(41234, c.puerto)
        assertArrayEquals(bueno.huella, c.huella); assertArrayEquals(bueno.codigo, c.codigo)
        // Una versión que añada algo que no obliga sigue valiendo.
        assertEquals(41234, CodigoDeEmparejar.lee("${bueno.escrito()}&nuevo=si").puerto)
        assertEquals(null, c.red)
    }

    @Test fun losCodigosMalos() {
        fun malo(p: Problema, s: String) = assertEquals(s, p, assertThrows(CodigoDeEmparejar.Malo::class.java) { CodigoDeEmparejar.lee(s) }.problema)
        val b = bueno.escrito()
        malo(Problema.NO_ES, ""); malo(Problema.NO_ES, "https://ejemplo.com"); malo(Problema.NO_ES, "arkaservidor:x?m=w"); malo(Problema.NO_ES, "a".repeat(5000))
        malo(Problema.OTRA_VERSION, b.replace(":1?", ":2?"))
        malo(Problema.OTRA_VERSION, b.replace("m=w", "m=z"))
        for (d in listOf("8.8.8.8", "127.0.0.1", "ejemplo.com", "0.0.0.0", "192.168.1", "192.168.1.256", "192.168.01.4", "3232235777", "169.254.2.2", "100.64.1.1", "172.32.0.1", "")) malo(Problema.NO_ES_DE_CASA, b.replace("192.168.1.41", d))
        malo(Problema.NO_ES, b.replace("p=41234", "p=80")); malo(Problema.NO_ES, b.replace("p=41234", "p=99999"))
        malo(Problema.NO_ES, b.replace(Regex("h=[^&]*"), "h=AAAA")); malo(Problema.NO_ES, b.replace(Regex("c=.*"), "c=AAAA"))
        val azar = Random(3)
        repeat(3000) { val x = StringBuilder(b); repeat(1 + azar.nextInt(4)) { x.setCharAt(azar.nextInt(x.length), azar.nextInt(256).toChar()) }; try { CodigoDeEmparejar.lee(x.toString()) } catch (_: CodigoDeEmparejar.Malo) {} }
    }

    @Test fun elCodigoDirecto() {
        for ((n, k) in listOf("DIRECT-ab" to "12345678", "DIRECT-ab-Infinix de José & hijos=?" .take(30) to "a &=?#%+/\"'~ 123", "DIRECT-" + "€".repeat(8) to "~".repeat(63))) {
            val red = checkNotNull(RedDirecta.de(n, k))
            val c = CodigoDeEmparejar("192.168.49.1", 41234, bueno.huella, bueno.codigo, red)
            val leido = CodigoDeEmparejar.lee(c.escrito())
            assertEquals(n, leido.red?.nombre); assertEquals(k, leido.red?.clave); assertArrayEquals(bueno.huella, leido.huella)
            // La clave no se escapa por donde se escriben los errores.
            for (dice in listOf("$c", "$red", "$leido", "${Estado(codigo = c.escrito())}")) assertFalse(dice, k in dice || B64.escribe(k.toByteArray()) in dice || n in dice)
        }
        val red = RedDirecta.de("DIRECT-ab-Arka", "clave-secreta-123")!!
        val b = CodigoDeEmparejar("192.168.49.1", 41234, bueno.huella, bueno.codigo, red).escrito()
        fun con(r: String, k: String) = b.replace(Regex("&r=[^&]*&k=.*"), "&r=$r&k=$k")
        fun e(s: String) = B64.escribe(s.toByteArray())
        val clave = e("clave-secreta-123"); val nombre = e("DIRECT-ab-Arka")
        // Falta algo, no es Base64, no es de Wi-Fi Direct, clave corta, larga, con controles o que no es ASCII.
        for (malo in listOf(b.replace(Regex("&k=.*"), ""), b.replace(Regex("&r=[^&]*"), ""), con("*", clave), con(nombre, "*"), con(e("MiCasa"), clave), con(e("DIRECT-" + "x".repeat(26)), clave), con(e("DIRECT-a\nb"), clave),
            con(B64.escribe("DIRECT-ab".toByteArray() + byteArrayOf(-1, -2)), clave), con(nombre, e("corta")), con(nombre, e("x".repeat(64))), con(nombre, e("clave\n12345")), con(nombre, e("contraseña")))) {
            val f = assertThrows(malo, CodigoDeEmparejar.Malo::class.java) { CodigoDeEmparejar.lee(malo) }
            assertEquals(malo, Problema.NO_ES, f.problema); assertEquals("NO_ES", f.message)
        }
        assertEquals(Problema.NO_ES_DE_CASA, assertThrows(CodigoDeEmparejar.Malo::class.java) { CodigoDeEmparejar.lee(b.replace("192.168.49.1", "8.8.8.8")) }.problema)
        val azar = Random(9)
        repeat(3000) { val x = StringBuilder(b); repeat(1 + azar.nextInt(4)) { x.setCharAt(azar.nextInt(x.length), azar.nextInt(256).toChar()) }; try { CodigoDeEmparejar.lee(x.toString()) } catch (m: CodigoDeEmparejar.Malo) { assertEquals(m.problema.name, m.message) } }
    }

    @Test fun deCasa() {
        for (si in listOf("10.0.0.1", "172.16.0.1", "172.31.255.1", "192.168.0.1")) assertTrue(si, Tramas.deCasa(InetAddress.getByName(si)))
        for (no in listOf("172.15.0.1", "192.169.0.1", "1.1.1.1", "::1", "fd00::1", "fe80::1", "127.0.0.1")) assertFalse(no, Tramas.deCasa(InetAddress.getByName(no)))
    }

    // ——— lo que llega al motor ———

    private fun limpia(s: String) = JSONObject(String(Peticion.limpia(s.toByteArray())))
    private val m = """"messages":[{"role":"user","content":"hola"}]"""

    @Test fun soloPasaLoDeLaLista() {
        val r = limpia("""{$m,"grammar":"root ::= x","json_schema":{},"chat_template":"x","chat_template_kwargs":{"a":1},"model":"/etc/passwd","lora":[],"temperature":99,"top_k":1e99,"n_predict":5000000,"seed":3,"enable_thinking":true,"stop":["a","",7],"min_p":"0"}""")
        assertEquals(setOf("messages", "temperature", "top_k", "n_predict", "seed", "enable_thinking", "stop"), r.keys().asSequence().toSet())
        assertEquals(5.0, r.getDouble("temperature"), 0.0)
        assertEquals(1000, r.getInt("top_k"))
        assertEquals(100_000, r.getInt("n_predict"))
        assertEquals("""["a"]""", r.getJSONArray("stop").toString())
    }

    @Test fun losMensajes() {
        val r = limpia("""{"messages":[{"role":"system","content":"s","mas":1},{"role":"user","content":[{"type":"text","text":"mira"},{"type":"image_url","image_url":{"url":"file:///data"}}]},
            {"role":"assistant","content":null,"tool_calls":[{"id":"1","type":"function","function":{"name":"leer","arguments":"{}"}}]},{"role":"tool","tool_call_id":"1","content":"ok"}]}""").getJSONArray("messages")
        assertEquals("""{"role":"system","content":"s"}""", r.getJSONObject(0).toString())
        assertEquals("mira", r.getJSONObject(1).getString("content"))
        assertEquals("leer", r.getJSONObject(2).getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getString("name"))
        assertEquals("1", r.getJSONObject(3).getString("tool_call_id"))
    }

    @Test fun lasPeticionesMalas() {
        val f = """{"type":"function","function":{"name":"%s","parameters":{}}}"""
        for (s in listOf("", "[]", "{", "{}", """{"messages":[]}""", """{"messages":[1]}""", """{"messages":[{"role":"root","content":"x"}]}""", """{"messages":[{"role":"user","content":7}]}""",
            """{"messages":[${List(300) { """{"role":"user","content":"x"}""" }.joinToString()}]}""", """{$m,"tools":[${f.format("rm -rf")}]}""", """{$m,"tools":[${List(40) { f.format("a$it") }.joinToString()}]}""",
            """{$m,"tools":[${f.format("a").replace("{}", """{"description":"${"x".repeat(70_000)}"}""")}]}""", """{$m,"x":${"[".repeat(40)}${"]".repeat(40)}}""",
            """{"messages":[{"role":"assistant","tool_calls":[{"function":{"name":"a","arguments":"${"[".repeat(40)}"}}]}]}""")) assertThrows(s.take(80), Peticion.Mala::class.java) { limpia(s) }
        val azar = Random(5)
        repeat(3000) { val b = """{$m,"tools":[${f.format("a")}],"temperature":1}""".toByteArray(); repeat(3) { b[azar.nextInt(b.size)] = azar.nextInt().toByte() }; try { Peticion.limpia(b) } catch (_: Peticion.Mala) {} }
    }

    @Test fun losEsquemasNoCrecenSinFin() {
        val r = limpia("""{$m,"tools":[{"type":"function","function":{"name":"a","description":"d","parameters":{"type":"object","properties":{"pattern":{"type":"string","pattern":"(a+)+","maxLength":999999999},"l":{"type":"array","items":{"type":"string"},"minItems":999999}},"required":["pattern"]}}}],"tool_choice":"auto"}""")
        val p = r.getJSONArray("tools").getJSONObject(0).getJSONObject("function").getJSONObject("parameters")
        // `pattern` como nombre de un dato se queda; como regla, no.
        assertEquals("""{"type":"string"}""", p.getJSONObject("properties").getJSONObject("pattern").toString())
        assertEquals("""["pattern"]""", p.getJSONArray("required").toString())
        assertFalse(r.toString().contains("999"))
    }

    // ——— lo que no puede haber ———

    private val fuente = File("src/main/java").walk().filter { it.extension == "kt" }.toList()

    @Test fun unSoloSitioAbreUnPuerto() {
        assertTrue(fuente.size > 10)
        assertEquals(listOf("Escucha.kt"), fuente.filter { Regex("ServerSocket\\(|DatagramSocket|\\.listen\\(|NsdManager|HttpServer").containsMatchIn(it.readText()) }.map { it.name })
        for (f in fuente) for (no in listOf("android.util.Log", "println(", "printStackTrace", "0.0.0.0", "BOOT_COMPLETED")) assertFalse("${f.name}: $no", f.readText().contains(no))
        val cpp = File("src/main/cpp/motor.cpp").readText()
        for (no in listOf("socket", "printf", "__android_log", "std::cout", "std::cerr", "fopen")) assertFalse(no, cpp.contains(no))
        // El reparto usa el RPC de ggml sin su transporte: por ahí no se abre, ni se llama a, ningún sitio.
        for (f in listOf("reparto.cpp", "reparto.h")) File("src/main/cpp/$f").readText().let { t -> for (no in listOf("getaddrinfo", "listen(", "bind(", "sys/socket", "netinet", "/transport.cpp", "rpc_start_server(", " printf(", "fprintf", "__android_log", "std::cout", "std::cerr")) assertFalse("$f: $no", t.contains(no)) }
    }

    /** Los dos teléfonos tienen que llevar el mismo motor: si cambia el de aquí, cambia lo que se dicen al empezar. */
    @Test fun laVersionDelRepartoEsLaDelMotor() {
        val commit = Regex("[0-9a-f]{40}").find(File("src/main/cpp/CMakeLists.txt").readText())!!.value
        assertTrue(com.zirakusa.arkaservidor.red.Puente.VERSION, com.zirakusa.arkaservidor.red.Puente.VERSION.endsWith("-" + commit.take(12)))
    }

    @Test fun lasDosAppsHablanLoMismo() {
        val arka = File("../../arka2/android/arka/src/main/java/com/zirakusa/telefonoservidor")
        for (f in listOf("Tramas.kt", "CodigoDeEmparejar.kt")) assertEquals(f, File(arka, f).readText(), File("src/main/java/com/zirakusa/telefonoservidor/$f").readText())
    }
}
