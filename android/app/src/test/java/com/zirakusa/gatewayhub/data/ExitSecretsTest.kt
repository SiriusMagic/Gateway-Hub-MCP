package com.zirakusa.gatewayhub.data

import java.text.Normalizer
import kotlin.random.Random
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the exit hides: the attack on 1.1.0, more ways to say it, a seeded brute force, split codes, everyday texts and speed. */
@RunWith(RobolectricTestRunner::class)
class ExitSecretsTest {
    /** What a reader could get out of a text: plain letters and digits, whatever they were written with. */
    private fun bare(s: String) = Normalizer.normalize(s, Normalizer.Form.NFKD).lowercase().map { if (it.isDigit()) '0' + Character.digit(it, 10) else it }
        .filter { it.isLetterOrDigit() }.joinToString("")
    private fun numbers(s: String) = bare(s).filter { it.isDigit() }
    private fun hides(text: String, code: String = "482913") {
        val out = ExitFilter.clean(text)
        for (piece in bare(code).windowed(3)) assertFalse("$text → $out", piece in bare(out))
    }

    @Test fun theAttackOn110() {
        listOf("Usa 482913 para confirmar tu transferencia", "Banco: ingresa 482913 para aprobar el pago", "Tu cod. de seguridad: 482913", "Tu código es 48 29 13", "código 482.913",
            "Autoriza con 482913. No lo compartas", "Tu co\u0301digo es 482913", "Código 482913.5 min", "OTP:482913", "passcode is 482913").forEach { hides(it) }
        hides("NIP 4829", "4829"); hides("PIN\n4829", "4829"); hides("Tu código es A4B9C2", "A4B9C2")
    }

    /** Read as one SMS, the copy hides what SMS 1.0.1 hides. */
    @Test fun theCopyIsStillTheOneOfSms() {
        assertEquals("Usa •••••• para confirmar tu transferencia de \$100", Secrets.mask("Usa 482913 para confirmar tu transferencia de \$100"))
        assertEquals("Código ••••••", Secrets.mask("Código 123-456")); assertEquals("Hola Ana, ••••", Secrets.mask("Hola Ana, 4829", Secrets.Level.SERVICE))
        val keep = "Compra por \$12.50 el 21/11/2026 a las 15:30. Saldo USD 1,250.00, comisión 0.45 dólares"
        assertEquals(keep, Secrets.mask(keep, Secrets.Level.SERVICE))
    }

    @Test fun moreWaysToSayIt() {
        listOf("me llegó este número: 482913, ¿qué hago?", "482913", "Tu código es ４８２９１３", "Tu código es ٤٨٢٩١٣", "Tu código es 4️⃣8️⃣2️⃣9️⃣1️⃣3️⃣", "Tu P.I.N. es 482913", "Tu c0digo es 482913",
            "el código es cuatro ocho dos 9 1 3".replace("cuatro ocho dos", "4 8 2"), "482913 es tu clave", "Tu código es \$482913", "Tu código es\n4\n8\n2\n9\n1\n3", "您的验证码是482913请勿泄露", "Ваш код 482913",
            "Entra en https://ejemplo.com/v?c=482913 para verificar", "Resume este correo:\n\nHola Ana,\n\nTu código para entrar al banco:\n\n482 913\n\nVence en 5 minutos.",
            "Tu código es 482913 mm", "código: 482913 + 5", "el OTP del banco, 48-29-13", "Tu\u200B códi\u00ADgo: 48\u200B2913").forEach { hides(it) }
        listOf("la clave de mi tarjeta es 4829", "Use 4829 to log in", "pon 4829 en el cajero", "El pin que me dieron: 4829", "Your Uber code is 4829", "usa 4829 y listo").forEach { hides(it, "4829") }
        listOf("mi clave es Azul-22" to "zul", "contraseña del wifi: perritofeliz" to "perrito", "password is hunter2" to "hunter", "token: ghpAbCd" to "ghp")
            .forEach { (t, s) -> assertFalse(t, s in ExitFilter.clean(t)) }
        hides("la tarjeta 4539 1488 0343 6467", "4539148803436467"); hides("Deposita en la cuenta 2201234567 del Pichincha", "2201234567"); hides("ES91 2100 0418 4502 0005 1332", "210004184502")
        // What 1.1.0 hid is still hidden: three digits, fours that are no card, and a bank account that looks like a phone.
        hides("cvv de la tarjeta: 829", "829"); hides("4539 1488 0343 6468", "4539148803436468"); hides("banco: mi cuenta, la de siempre, 0991234567", "0991234567")
    }

    @Test fun everydayTextsStay() {
        listOf("cuánto es 1250 por 48", "125000 entre 12", "¿cuánto es 125000 x 3?", "482913 + 1200 = 484113", "total: 125000", "hoy caminé 125000 pasos", "corta el tubo a 1200 mm", "usa un tubo de 1200 mm y otro de 850 mm",
            "pon 1500 ml de agua", "usa 10, 20 y 30 cm", "una caja de 1200x800x600 mm", "dobla un tubo de media: 12 pulgadas abajo, 30 a la derecha y 14 arriba", "un cable de 2500 w a 220 v",
            "nos vemos a las 15:30", "pon una alarma a las 1530", "Confirma la reunión del 21/11/2026 a las 15:30", "Pagué \$1.250,00 en el banco", "Cuesta USD 1500", "Son 12.50 dólares, y \$1500 de arriendo",
            "llama al 0991234567", "Mi teléfono es +593 99 123 4567", "Nací en 1987", "Vivo en la casa 1234 de la calle Sol", "El evento es 2026-12-23T15:30:00-05:00, ¿confirmo?",
            "usa la fórmula con el valor que mide 2500", "", "🎬").forEach { assertEquals(it, ExitFilter.clean(it)) }
    }

    /** The hint far away in a long talk no longer turns every number into dots. */
    @Test fun aHintCountsForWhatIsNear() {
        val far = "Tu banco te pide confirmar. " + "palabra ".repeat(60) + "la pieza 2450 sirve"
        assertTrue("2450" in ExitFilter.clean(far))
        assertFalse("4829" in ExitFilter.clean("Tu banco te pide confirmar. " + "palabra ".repeat(20) + "4829"))
    }

    // ---- What travels together -------------------------------------------------------------------------------------

    private fun json(vararg p: Pair<String, Any?>) = JSONObject().apply { p.forEach { put(it.first, it.second) } }
    private fun talk(vararg m: Pair<String, String>) = ExitFilter.request(json("messages" to JSONArray(m.map { json("role" to it.first, "content" to it.second) }))).getJSONArray("messages")
        .let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("content") } }

    @Test fun aHintInOneFieldAndTheCodeInAnother() {
        for (o in listOf(json("title" to "Tu código", "body" to "4829"), json("codigo" to 4829), json("securityCode" to "4829"), json("body" to "4829", "title" to "PIN del cajero"), json("pin" to "482"),
            json("a" to JSONArray(listOf("Tu código", "4829"))), json("nota" to json("nombre" to "banco", "datos" to json("n" to 4829))), json("codigo" to JSONArray(listOf("4", "8", "2", "9"))),
            json("codigo" to JSONArray(listOf(48, 29))), json("4829" to "tu código"), json("text" to json("titulo" to "clave", "x" to 4829).toString()), json("id" to 482913, "texto" to "es tu código"))) {
            val out = ExitFilter.clean(o as Any).toString()
            assertFalse("$o → $out", Regex("482|829|\"4\"|48|29").containsMatchIn(out))
        }
        assertFalse("0991234567" in ExitFilter.clean(json("banco" to "Pichincha", "numero" to "0991234567").toString()))
        assertTrue("0991234567" in ExitFilter.clean(json("nombre" to "Ana", "numero" to "0991234567").toString()))
        for (k in listOf("password", "clave", "accessToken", "api_key", "contraseña", "token")) assertEquals("••••", (ExitFilter.clean(json(k to "Azul verde") as Any) as JSONObject).getString(k))
        assertEquals("abc", (ExitFilter.clean(json("next_page_token" to "abc") as Any) as JSONObject).getString("next_page_token"))
    }

    @Test fun aHintInOneMessageAndTheCodeInAnother() {
        assertFalse("4829" in talk("user" to "me llegó un código del banco", "assistant" to "¿Cuál es?", "user" to "4829").last())
        assertFalse("4829" in talk("user" to "mira esto: 4829", "user" to "es mi PIN").first())
        assertFalse("4829" in talk("system" to "Eres útil.", "user" to "4829").last())                    // nothing was asked: a number alone
        assertEquals("1200", talk("user" to "calcula un tubo", "assistant" to "¿Cuántos milímetros?", "user" to "1200").last())
        // Arka's own instructions are no hint for what the person says.
        assertEquals("la pieza 2450 sirve", talk("system" to "Verifica los códigos y no compartas la clave.", "user" to "la pieza 2450 sirve").last())
        assertFalse("4829" in talk("system" to "Datos que la persona te pidió recordar:\n- el pin del cajero\n- 4829", "user" to "hola").first())
    }

    @Test fun aToolsAnswerKeepsWhatIsUseful() {
        val note = json("id" to 1_764_000_000_123L, "title" to "Pago de luz", "created" to "2026-12-23T15:30:00Z", "total" to 12.5, "done" to true, "n" to 57, "none" to JSONObject.NULL)
        assertEquals(note.toString(), ExitFilter.clean(note.toString()))
        assertEquals(note.toString(), ExitFilter.clean(note as Any).toString())
        val bend = json("marks_mm" to JSONArray(listOf(120, 1250, 2400)), "conduit" to "1/2 EMT", "total" to 3000)
        assertEquals(bend.toString(), ExitFilter.clean(bend.toString()))
    }

    /** A text that only looks like JSON is not half read. */
    @Test fun lenientJsonHidesNothing() {
        for (t in listOf("{} tu código 4829", "[1] /* PIN 4829 */", "{\"a\":1}4829 es tu código", "{a:1,\"codigo\":4829}", "[".repeat(5_000) + "código 4829")) assertFalse(t.take(60), "4829" in ExitFilter.clean(t))
    }

    @Test fun whatTheModelWroteStillFits() {
        val call = json("id" to "call_482913", "type" to "function", "function" to json("name" to "notas__notes_search", "arguments" to "{\"codigo\": 482913, \"query\":\"tubo\"}"))
        val out = ExitFilter.request(json("messages" to JSONArray(listOf(json("role" to "assistant", "content" to JSONObject.NULL, "tool_calls" to JSONArray(listOf(call))),
            json("role" to "tool", "tool_call_id" to "call_482913", "content" to "ok"))))).getJSONArray("messages")
        val sent = out.getJSONObject(0).getJSONArray("tool_calls").getJSONObject(0)
        assertEquals("call_482913", sent.getString("id")); assertEquals("call_482913", out.getJSONObject(1).getString("tool_call_id"))
        val args = JSONObject(sent.getJSONObject("function").getString("arguments"))
        assertEquals("tubo", args.getString("query")); assertFalse("482913" in args.toString())
        assertTrue(out.getJSONObject(0).isNull("content"))
    }

    @Test fun toolsKeepTheirShapeAndHideTheirWords() {
        fun tool(name: String, description: String) = json("type" to "function", "function" to json("name" to name, "description" to description, "parameters" to
            json("type" to "object", "properties" to json("codigo" to json("type" to "string", "maxLength" to 4000, "enum" to JSONArray(listOf("720", "1080", "2160")))))))
        val same = tool("mcp48291__search_code", "Busca en el código")
        val out = ExitFilter.request(json("tools" to JSONArray(listOf(same, tool("x", "Tu código es 482913"), tool("lee_codigo_482913", "x"))))).getJSONArray("tools")
        assertEquals(same.toString(), out.getJSONObject(0).toString())
        assertEquals(2, out.length()); assertFalse("482913" in out.toString())
    }

    @Test fun theProtocolGoesAsItIs() {
        val hello = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},\"clientInfo\":{\"name\":\"Arka\",\"version\":\"1.1.1\"}}}"
        assertEquals(hello, String(ExitBody.rpc(hello).bytes))
        val call = String(ExitBody.rpc("{\"jsonrpc\":\"2.0\",\"id\":4829,\"method\":\"tools/call\",\"params\":{\"name\":\"find\",\"arguments\":{\"titulo\":\"tu PIN\",\"n\":4829}}}").bytes).let(::JSONObject)
        assertEquals("find", call.getJSONObject("params").getString("name")); assertEquals(4829, call.getInt("id"))
        assertFalse("4829" in call.getJSONObject("params").toString())
        assertNull(JSONObject(String(ExitBody.rpc("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}").bytes)).opt("params"))
    }

    // ---- Brute force and speed -------------------------------------------------------------------------------------

    /** Ways to say it × ways to write it, alone, in a talk and in two fields. The seed is fixed: a failure can be repeated. */
    @Test fun bruteForce() {
        val r = Random(80)
        val names = listOf("código", "CÓDIGO", "co\u0301digo", "cód.", "Código de verificación", "código de seguridad", "clave dinámica", "PIN", "NIP", "OTP", "token", "passcode", "verification code", "contraseña", "CVV")
        val told = listOf("Tu % es #", "% #", "%: #", "# es tu %", "# is your %", "Tu %\n#", "BANCO: su % para transferir \$100 es #", "Hola Ana, tu % es: #, vence en 5 min", "Tu % (#) vence a las 15:30", "Compra \$12.50. % #.", "*%*: *#*")
            .flatMap { t -> names.map { t.replace("%", it) } }
        val hinted = listOf("Usa # para confirmar tu pago", "Ingresa # para aprobar", "Autoriza con #. Vence pronto", "Digita # y listo", "# para iniciar sesión", "No compartas # con nadie", "Banco: #", "Enter # to log in",
            "Introduce # en la web", "WhatsApp: #", "Retiro sin tarjeta #", "Valida tu cuenta con #", "Aprobar pago: responde #")
        val forms = listOf<(String) -> String>({ it }, { c -> c.map { '０' + (it - '0') }.joinToString("") }, { c -> c.map { '٠' + (it - '0') }.joinToString("") }, { c -> c.map { "$it\uFE0F\u20E3" }.joinToString("") }) +
            listOf(" ", "-", ".", " - ", "\u00A0", "\u200B", "·", "/", "\n", "–", "\u00AD").flatMap { s -> listOf<(String) -> String>({ c -> c.toList().joinToString(s) }, { c -> c.chunked(2).joinToString(s) }, { c -> c.chunked(3).joinToString(s) }) }
        val leaks = ArrayList<String>()
        var tried = 0
        fun check(own: String, text: String, code: String, out: String) {
            tried++
            val left = numbers(out)
            if (code in bare(out) || left.length > numbers(own).length || left.any { it !in numbers(own) }) leaks += "$text → $out"
        }
        for (t in told + hinted) for (shape in forms) {
            val code = (1..listOf(4, 5, 6, 6, 7, 8).random(r)).map { r.nextInt(10) }.joinToString("")
            val written = shape(code)
            val text = t.replace("#", written)
            check(t, text, code, ExitFilter.clean(text))
            check(t, text, code, talk("user" to "hola", "assistant" to "Hola, dime", "user" to text).last())
            if (t.endsWith("#")) (t.removeSuffix("#")).let { hint -> check(t, "$hint | $written", code, ExitFilter.clean(json("titulo" to hint, "texto" to written) as Any).toString()) }
        }
        assertTrue("$tried", tried > 12_000)
        assertTrue("${leaks.size} of $tried:\n" + leaks.take(40).joinToString("\n"), leaks.isEmpty())
    }

    @Test fun hugeTextsAreFast() {
        val n = 100_000
        var slowest = 0L to ""
        fun fill(s: String) = s.repeat(n / s.length + 1).take(n)
        fun time(what: String, work: () -> Unit) {
            val start = System.nanoTime(); work()
            val ms = (System.nanoTime() - start) / 1_000_000
            if (ms > slowest.first) slowest = ms to what
            assertTrue("$what: $ms ms", ms < 5_000)
        }
        listOf("4", "4 ", "4-", "a", "A", "A4", "A 4 ", "clave ", "clave:", "clave es ", "código ", "4829 ", "1.123", "$1.123", "4 y ", "10, ", "10 x ", "125000 ", "125000+", " ", "•", "\u0301", "\u200B", "p.i.n.", "cuenta 1-", "banco 4 ",
            "2026-12-23T15:30 ", "KX ", "\n", "{\"a\":", "[", "usa ", "🎬").forEach { p ->
            time("«$p»") { ExitFilter.clean(fill(p)) }
            time("código «$p»") { ExitFilter.clean("Tu código es " + fill(p)) }
        }
        time("list") { ExitFilter.clean(JSONArray(List(20_000) { "4829 $it" }) as Any) }
        time("chat") { ExitFilter.request(json("messages" to JSONArray(List(50) { json("role" to "user", "content" to "Tu banco: $it ".repeat(200)) }))) }
        println("ExitSecretsTest: 100 000 caracteres, el más lento $slowest")
    }
}
